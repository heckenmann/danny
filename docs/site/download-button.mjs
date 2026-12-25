import { recommendDownload } from './download-recommendation.mjs';
import { releaseCard } from './release-card.mjs';
import { fetchLatestRelease } from './release-downloads.mjs';

// Keep GitHub links functional without JavaScript or native dialog support.
const dialog = document.querySelector('#downloads');
if (typeof dialog?.showModal === 'function') initializeDownloads(dialog);

function initializeDownloads(dialog) {
    const button = document.querySelector('#recommended-download');
    const content = dialog.querySelector('#release-download-content');
    const status = dialog.querySelector('#release-download-status');
    const fallback = dialog.querySelector('#release-download-fallback');
    const systems = ['windows', 'macos', 'linux'];
    let opener;
    let pointerStartedOutside = false;
    let load;
    let latest;
    let selected;

    function pick(system) {
        selected = system;
        const inputs = Array.from(content.querySelectorAll('input[name="download-platform"]'));
        for (const input of inputs) input.checked = input.value === system;
        for (const panel of content.querySelectorAll('.installer-panel')) panel.hidden = panel.id !== 'latest-' + system;
        const placeholder = content.querySelector('.platform-placeholder');
        if (placeholder) placeholder.hidden = inputs.some(input => input.checked);
    }

    function platformAtHash(hash) {
        return systems.find(system => hash === '#latest-' + system);
    }

    const hints = navigator.userAgentData;
    const basic = {
        platform: hints?.platform || navigator.platform,
        mobile: hints?.mobile,
        userAgent: navigator.userAgent,
        maxTouchPoints: navigator.maxTouchPoints,
    };

    async function refineRecommendedInstaller() {
        try {
            const { architecture, bitness } = await hints?.getHighEntropyValues?.(['architecture', 'bitness']) ?? {};
            const recommendation = recommendDownload(latest, { ...basic, architecture, bitness });
            for (const link of content.querySelectorAll('.installer-link')) {
                if (link.href === recommendation?.href) link.classList.add('installer-primary');
            }
        } catch {
            // Installer choices are already usable.
        }
    }

    function loadInstallers() {
        if (latest || load) return;
        status.textContent = 'Loading the latest release…';
        load = fetchLatestRelease().then(release => {
            // Only strictly validated version tags and allowlisted release assets reach the renderer.
            latest = release;
            content.insertAdjacentHTML('beforeend', releaseCard(release));
            status.textContent = 'Installer options loaded.';
            status.classList.add('sr-only');
            fallback.hidden = true;
            const chooser = content.querySelector('.platform-chooser');
            if (chooser) chooser.hidden = false;
            const recommendation = recommendDownload(release, basic);
            const recommendedSystem = platformAtHash(recommendation?.href)
                ?? Object.entries(release.platforms)
                    .find(([, installers]) => installers.some(installer => installer.url === recommendation?.href))?.[0];
            const requested = selected ?? recommendedSystem;
            pick(release.platforms[requested]?.length ? requested : undefined);
            void refineRecommendedInstaller();
        }).catch(() => {
            status.textContent = 'Could not load installers. Open the latest release on GitHub.';
        }).finally(() => { load = undefined; });
    }

    function show(trigger) {
        if (dialog.open) return;
        opener = trigger;
        dialog.showModal();
        loadInstallers();
    }

    function openFromHash() {
        const system = platformAtHash(location.hash);
        if (system) pick(system);
        if (system || location.hash === '#downloads') show(button);
    }

    function outside(event) {
        const bounds = dialog.getBoundingClientRect();
        return event.target === dialog && (event.clientX < bounds.left || event.clientX > bounds.right
            || event.clientY < bounds.top || event.clientY > bounds.bottom);
    }

    content.addEventListener('change', event => {
        if (event.target.matches('input[name="download-platform"]')) pick(event.target.value);
    });

    for (const trigger of document.querySelectorAll('[data-open-downloads]')) {
        trigger.setAttribute('aria-haspopup', 'dialog');
        trigger.setAttribute('aria-controls', dialog.id);
        trigger.addEventListener('click', event => {
            if (event.button !== 0 || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
            event.preventDefault();
            show(trigger);
        });
    }
    dialog.querySelector('.download-dialog-close').addEventListener('click', () => dialog.close());
    dialog.addEventListener('pointerdown', event => { pointerStartedOutside = outside(event); });
    dialog.addEventListener('click', event => {
        if (pointerStartedOutside && outside(event)) dialog.close();
        pointerStartedOutside = false;
    });
    dialog.addEventListener('close', () => {
        pointerStartedOutside = false;
        opener?.focus({ preventScroll: true });
        opener = undefined;
    });
    window.addEventListener('hashchange', openFromHash);
    openFromHash();
}
