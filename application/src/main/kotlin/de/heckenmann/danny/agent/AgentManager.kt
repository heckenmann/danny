/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent

import de.heckenmann.danny.agent.config.AgentToolConfigService
import de.heckenmann.danny.agent.conversation.AgentManagerConversationOps
import de.heckenmann.danny.agent.conversation.ConversationCompletionEventBus
import de.heckenmann.danny.agent.conversation.ConversationHistoryPage
import de.heckenmann.danny.agent.conversation.WelcomeMessageComposer
import de.heckenmann.danny.agent.provider.ProviderCatalogService
import de.heckenmann.danny.agent.text.AgentResponseCoordinator
import de.heckenmann.danny.agent.tools.ToolCallEvent
import de.heckenmann.danny.agent.tools.ToolEventBus
import de.heckenmann.danny.config.AppConfigBean
import de.heckenmann.danny.knowledge.ConversationStore
import de.heckenmann.danny.knowledge.InMemoryMainAgentLongTermMemoryStore
import de.heckenmann.danny.knowledge.MainAgentLongTermMemoryStore
import de.heckenmann.danny.knowledge.MemoryStore
import de.heckenmann.danny.knowledge.PersistenceStores
import de.heckenmann.danny.knowledge.SubAgentStore
import de.heckenmann.danny.knowledge.TodoStore
import de.heckenmann.danny.orchestration.AutonomousCoordinator
import de.heckenmann.danny.protocol.ConversationStreamUpdate
import de.heckenmann.danny.protocol.LifecyclePort
import de.heckenmann.danny.protocol.LifecycleState
import de.heckenmann.danny.todo.Todo
import de.heckenmann.danny.todo.TodoEventBus
import de.heckenmann.danny.todo.TodoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * Main orchestration facade for chat, history, todos, and sub-agent coordination.
 *
 * Use cases: UC-0000002, UC-0000003, UC-0000005, UC-0000006, UC-0000014, UC-0000015,
 * UC-0000016, UC-0000017, UC-0000018, UC-0000040.
 */
@Service
class AgentManager
    @Autowired
    constructor(
        internal val conversationStore: ConversationStore,
        internal val todoStore: TodoStore,
        internal val subAgentStore: SubAgentStore,
        internal val memoryStore: MemoryStore,
        internal val mainAgentLongTermMemoryStore: MainAgentLongTermMemoryStore,
        val llmProvider: LLMProvider,
        internal val agentToolConfigService: AgentToolConfigService,
        internal val toolEventBus: ToolEventBus,
        internal val todoEventBus: TodoEventBus,
        internal val appConfig: AppConfigBean,
        internal val scope: CoroutineScope,
        internal val lifecycle: LifecyclePort,
        internal val parallelismProvider: ParallelismProvider,
        internal val agentStatusCallbackAdapter: AgentStatusCallbackAdapter,
        val subAgentExecutionControl: SubAgentExecutionControl,
        internal val providerCatalog: ProviderCatalogService,
        internal val conversationCompletionEvents: ConversationCompletionEventBus,
        internal val todoToolScopeSource: TodoToolScopeSource,
        internal val taskExecutionService: de.heckenmann.danny.task.TaskExecutionService? = null,
    ) : DisposableBean {
        internal constructor(
            stores: PersistenceStores,
            llmProvider: LLMProvider,
            agentToolConfigService: AgentToolConfigService,
            toolEventBus: ToolEventBus,
            todoEventBus: TodoEventBus,
            appConfig: AppConfigBean,
            mainAgentLongTermMemoryStore: MainAgentLongTermMemoryStore = InMemoryMainAgentLongTermMemoryStore(),
            scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            lifecycle: LifecyclePort = LifecycleState(),
            parallelismProvider: ParallelismProvider = ParallelismProvider(appConfig),
            agentStatusCallbackAdapter: AgentStatusCallbackAdapter = AgentStatusCallbackAdapter(),
            subAgentExecutionControl: SubAgentExecutionControl = SubAgentExecutionControl(stores),
            providerCatalog: ProviderCatalogService = ProviderCatalogService(stores, appConfig),
            conversationCompletionEvents: ConversationCompletionEventBus = ConversationCompletionEventBus(),
        ) : this(
            stores,
            stores,
            stores,
            stores,
            mainAgentLongTermMemoryStore,
            llmProvider,
            agentToolConfigService,
            toolEventBus,
            todoEventBus,
            appConfig,
            scope,
            lifecycle,
            parallelismProvider,
            agentStatusCallbackAdapter,
            subAgentExecutionControl,
            providerCatalog,
            conversationCompletionEvents,
            TodoToolScopeSource(),
        )

        internal lateinit var autonomousCoordinator: AutonomousCoordinator
        internal lateinit var responseCoordinator: AgentResponseCoordinator
        internal var todoManager: TodoManager = TodoManager(todoStore, todoEventBus)
        internal val welcomeMessageComposer = WelcomeMessageComposer(llmProvider, appConfig, providerCatalog)
        internal val subAgentJobScheduler = SubAgentJobScheduler(parallelismProvider, subAgentExecutionControl)
        internal val conversationOpsProvider = ConversationOpsProvider(toolEventBus)
        internal val subAgentOpsProvider = SubAgentOpsProvider()
        internal val subAgents: Map<String, SubAgent> get() = subAgentOpsProvider.allSubAgents
        internal val activeJobsByAgentId = ConcurrentHashMap<String, Int>()
        internal val conversationHistory = mutableListOf<Message>()
        internal var loadedHistoryCount: Int = 0
        internal val finishedToolEventsByRequestId get() = conversationOpsProvider.finishedToolEventsByRequestId
        private var toolEventListenerHandle: AutoCloseable? = null
        private var todoPersistenceListenerHandle: AutoCloseable? = null
        private var todoReviewListenerHandle: AutoCloseable? = null

        private val lifecycleOps = AgentManagerLifecycleOps(this)
        internal val conversationOps = AgentManagerConversationOps(this)
        internal val autonomyOps = AgentManagerAutonomyOps(this)
        internal lateinit var todoTrigger: AgentTodoTrigger

        init {
            lifecycleOps.loadAgentsFromDb()
            todoManager.loadInitialTodos()
            recoverInterruptedTodos(todoManager)
            todoPersistenceListenerHandle = todoEventBus.addListener(lifecycleOps::persistTodoChange)
            conversationOpsProvider.setBuildMainRequest(conversationOps::buildMainRequest)
            conversationOpsProvider.setBuildMainSystemContextPrompt(conversationOps::buildMainSystemContextPrompt)
            conversationOpsProvider.setLoadRecentHistoryFromDb(conversationOps::loadRecentHistoryFromDb)
            conversationOpsProvider.setLoadMainAgentContextFromDb(conversationOps::loadMainAgentContextFromDb)
            conversationOpsProvider.setPersistMessage(conversationOps::persist)
            conversationOpsProvider.setBeginConversationRequest { conversationOps.beginConversationRequest() }
            subAgentOpsProvider.setSaveSubAgent(lifecycleOps::saveAgentToDb)
            subAgentOpsProvider.setCreateAgent { name, role, templateName -> lifecycleOps.createAgent(name, role, templateName) }
            subAgentOpsProvider.setNotifyAgent(agentStatusCallbackAdapter::notify)
            responseCoordinator =
                AgentResponseCoordinator(llmProvider, conversationOpsProvider)
            autonomousCoordinator =
                AutonomousCoordinator(
                    todoManager = todoManager,
                    llmProvider = llmProvider,
                    todoStore = todoStore,
                    memoryStore = memoryStore,
                    agentToolConfigService = agentToolConfigService,
                    jobScheduler = subAgentJobScheduler,
                    parallelismProvider = parallelismProvider,
                    todoEventBus = todoEventBus,
                    conversationOps = conversationOpsProvider,
                    subAgentOps = subAgentOpsProvider,
                    executionControl = subAgentExecutionControl,
                    toolScopes = todoToolScopeSource::create,
                    taskExecutionService = taskExecutionService,
                )
            todoTrigger =
                AgentTodoTrigger(
                    scope = scope,
                    conversationOps = conversationOps,
                    llmProvider = llmProvider,
                    responseCoordinator = responseCoordinator,
                    toolEventBus = toolEventBus,
                    lifecycle = lifecycle,
                    completionEvents = conversationCompletionEvents,
                )
            todoReviewListenerHandle = registerTodoTerminalReviewListener()
            toolEventListenerHandle = conversationOpsProvider.registerToolEventListener(conversationOps::recordToolCall)
            conversationOps.loadConversationFromDb()
        }

        override fun destroy() {
            lifecycle.beginShutdown()
            runCatching { todoPersistenceListenerHandle?.close() }.fold(onSuccess = {}, onFailure = {})
            runCatching { todoReviewListenerHandle?.close() }.fold(onSuccess = {}, onFailure = {})
            runCatching { toolEventListenerHandle?.close() }.fold(onSuccess = {}, onFailure = {})
            runCatching { autonomousCoordinator.close() }.fold(onSuccess = {}, onFailure = {})
            runCatching { subAgentJobScheduler.close() }.fold(onSuccess = {}, onFailure = {})
            scope.cancel()
        }

        /**
         * Returns all sub-agents from the in-memory map.
         */
        fun getSubAgents(): List<SubAgent> = lifecycleOps.getSubAgents()

        /**
         * Returns a sub-agent by ID from the in-memory map, or null if not found.
         */
        fun getSubAgent(id: String): SubAgent? = lifecycleOps.getSubAgent(id)

        internal fun saveSubAgent(agent: SubAgent) {
            lifecycleOps.saveAgentToDb(agent)
        }

        /**
         * Returns all todos from the database.
         */
        fun getTodosFromDb(): List<Todo> = lifecycleOps.getTodosFromDb()

        /** Returns a summary of todo counts from the database. */
        fun getTodoSummaryFromDb(): TodoSummary = lifecycleOps.getTodoSummaryFromDb()

        /**
         * Creates a new sub-agent with the given name, role, and template.
         */
        fun createAgent(
            name: String,
            role: String,
            templateName: String = "researcher",
        ): SubAgent =
            lifecycleOps.createAgent(name, role, templateName).also {
                autonomousCoordinator.signalWork()
            }

        /**
         * Updates an existing sub-agent's name, role, or config. Returns true if the agent was found and updated.
         */
        fun updateAgent(
            id: String,
            name: String? = null,
            role: String? = null,
            config: AgentConfig? = null,
        ): Boolean =
            lifecycleOps.updateAgent(id, name, role, config).also { updated ->
                if (updated) autonomousCoordinator.signalWork()
            }

        /**
         * Deletes a sub-agent by ID. Returns true if the agent was found and deleted.
         */
        fun deleteAgent(id: String): Boolean = lifecycleOps.deleteAgent(id)

        /** Returns all sub-agents directly from the database. */
        fun getSubAgentsFromDb(): List<SubAgent> = lifecycleOps.getSubAgentsFromDb()

        /**
         * Returns a snapshot of the current sub-agent job queue.
         */
        fun getSubAgentJobQueueSnapshot(): SubAgentJobQueueSnapshot = subAgentJobScheduler.snapshot()

        /**
         * Sends a user message to the main agent and returns the assistant response.
         */
        suspend fun sendMessage(
            content: String,
            token: CancellationToken? = null,
        ): String = conversationOps.sendMessage(content, token)

        /** Sends a main-agent message with a server-assigned identity for observing its tool results. */
        internal suspend fun sendMessage(
            content: String,
            requestId: String,
        ): String = conversationOps.sendMessage(content, requestId = requestId)

        /** Streams a user message while preserving caller-provided conversation entry identities. */
        suspend fun streamMessage(
            content: String,
            token: CancellationToken? = null,
            onChunk: (ConversationStreamUpdate) -> Unit,
            userEntryId: String,
            assistantEntryId: String,
            clientDataRequester: de.heckenmann.danny.protocol.ClientDataRequestPort? = null,
        ): String = conversationOps.streamMessage(content, token, onChunk, userEntryId, assistantEntryId, clientDataRequester)

        /**
         * Cancels all running sub-agent jobs. Returns the set of cancelled job IDs.
         */
        fun cancelAllRunningActions(): Set<String> = subAgentJobScheduler.cancelAllJobs()

        /**
         * Cancels all active (non-completed, non-cancelled) todos.
         */
        fun cancelAllActiveTodos() = lifecycleOps.cancelAllActiveTodos()

        /**
         * Cancels all work owned by the manager before the application context is closed.
         * Cancelling the manager scope first prevents cancellation finalizers from persisting
         * agent state after the persistence layer has started shutting down.
         */
        fun cancelActiveWork() = lifecycleOps.cancelActiveWork()

        /**
         * Clears the in-memory conversation history.
         */
        fun clearHistory() = conversationOps.clearHistory()

        /**
         * Adds a welcome message to the conversation after a history reset.
         */
        suspend fun addWelcomeMessageAfterReset(): de.heckenmann.danny.agent.conversation.WelcomeResult =
            conversationOps.addWelcomeMessageAfterReset()

        /**
         * Returns the current in-memory conversation history.
         */
        fun getHistory(): List<Message> = conversationOps.getHistory()

        /**
         * Appends a system message to the conversation history.
         */
        fun appendSystemMessage(
            content: String,
            metadata: String? = null,
            contextPolicy: ConversationContextPolicy = ConversationContextPolicy.SUMMARY_SOURCE,
        ) {
            conversationOps.persist(Message(role = "system", content = content, metadata = metadata, contextPolicy = contextPolicy))
        }

        /**
         * Records a tool call event in the conversation history.
         */
        fun recordToolCall(event: ToolCallEvent) = conversationOps.recordToolCall(event)

        /** Persists a tool-calling assistant turn before the provider executes its declared calls. */
        internal fun recordProviderAssistantTurn(
            turn: ProviderTurnResponse,
            turnId: String,
            requestId: String,
        ): Message = conversationOps.recordProviderAssistantTurn(turn, turnId, requestId)

        /**
         * Deletes a message from the conversation history by its ID.
         */
        fun deleteMessageById(id: String) = conversationOps.deleteMessageById(id)

        /**
         * Updates the content of a message in the conversation history by its ID.
         */
        fun updateMessageContentById(
            id: String,
            newContent: String,
        ) = conversationOps.updateMessageContentById(id, newContent)

        /**
         * Loads older conversation history from the database, paginated by [pageSize].
         */
        fun loadOlderHistory(pageSize: Int = AgentManagerConstants.HISTORY_PAGE_SIZE): List<Message> =
            conversationOps.loadOlderHistory(pageSize)

        /** Returns an immutable older page without changing the active in-memory history. */
        fun readOlderHistoryPage(
            offset: Int,
            pageSize: Int = AgentManagerConstants.HISTORY_PAGE_SIZE,
        ): ConversationHistoryPage = conversationOps.readOlderHistoryPage(offset, pageSize)

        /** Returns an immutable latest page without changing the active in-memory history. */
        fun readLatestHistoryPage(limit: Int = AgentManagerConstants.HISTORY_PAGE_SIZE): ConversationHistoryPage =
            conversationOps.readLatestHistoryPage(limit)

        /**
         * Loads the latest messages from the database and appends any that are
         * missing from the in-memory history.
         *
         * @return the updated history list (newest messages appended).
         */
        fun loadLatestHistory(limit: Int = AgentManagerConstants.HISTORY_PAGE_SIZE): List<Message> =
            conversationOps.loadLatestHistory(limit)

        /**
         * Clears the in-memory conversation history and reloads the latest page
         * from the database. Used by the scroll-to-bottom button to guarantee
         * the user lands on the newest persisted message without paging through
         * intermediate chunks.
         *
         * @return the reloaded history list.
         */
        fun refreshHistoryToLatest(limit: Int = AgentManagerConstants.HISTORY_PAGE_SIZE): List<Message> =
            conversationOps.refreshHistoryToLatest(limit)

        /** Seeds the default UX improvement todos when they are not already present. */
        fun seedUxTodos() = autonomyOps.seedUxTodos()

        /** Starts autonomous todo processing, optionally seeding the default backlog. */
        fun startAutonomousProcessing(seed: Boolean = true) = autonomyOps.startAutonomousProcessing(seed)

        /** Starts autonomous mode with a user-provided goal. */
        fun startAutonomousMode(goal: String) = autonomyOps.startAutonomousMode(goal)
    }
