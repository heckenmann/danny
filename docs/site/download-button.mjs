import { recommendDownload } from './download-recommendation.mjs';

// Keep GitHub links functional without JavaScript or native dialog support.
const dialog = document.querySelector('#downloads');
if (typeof dialog?.showModal === 'function') initializeDownloads(dialog);

function initializeDownloads(dialog) {
    const button = document.querySelector('#recommended-download');
    const card = dialog.querySelector('.release-card');
    const chooser = card?.querySelector('.platform-chooser');
    const inputs = Array.from(chooser?.querySelectorAll('input') ?? []);
    const panels = Array.from(card?.querySelectorAll('.installer-panel') ?? []);
    const placeholder = card?.querySelector('.platform-placeholder');
    const platforms = Object.fromEntries(['windows', 'macos', 'linux'].map(system => [
        system, Array.from(dialog.querySelectorAll(`#latest-${system} a`), a => ({ url: a.href })),
    ]));
    let opener;
    let pointerStartedOutside = false;

    function pick(system) {
        for (const input of inputs) input.checked = input.value === system;
        for (const panel of panels) panel.hidden = panel.id !== 'latest-' + system;
        if (placeholder) placeholder.hidden = inputs.some(input => input.checked);
    }

    function platformAtHash(hash) {
        return panels.find(panel => '#' + panel.id === hash)?.id.slice('latest-'.length);
    }

    function show(trigger) {
        if (dialog.open) return;
        opener = trigger;
        dialog.showModal();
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

    const hints = navigator.userAgentData;
    const basic = {
        platform: hints?.platform || navigator.platform,
        mobile: hints?.mobile,
        userAgent: navigator.userAgent,
        maxTouchPoints: navigator.maxTouchPoints,
    };
    const initial = recommendDownload({ platforms }, basic);
    const system = platformAtHash(initial?.href);
    pick(system);
    if (chooser) chooser.hidden = false;
    chooser?.addEventListener('change', event => {
        if (inputs.includes(event.target)) pick(event.target.value);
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

    // Late architecture hints may highlight an installer, never switch the visitor's tab.
    async function refineRecommendedInstaller() {
        try {
            const { architecture, bitness } = await hints?.getHighEntropyValues?.(['architecture', 'bitness']) ?? {};
            const recommendation = recommendDownload({ platforms }, { ...basic, architecture, bitness });
            for (const link of card?.querySelectorAll('.installer-link') ?? []) {
                if (link.href === recommendation?.href) link.classList.add('installer-primary');
            }
        } catch {
            // Installer choices are already usable.
        }
    }
    void refineRecommendedInstaller();
}
