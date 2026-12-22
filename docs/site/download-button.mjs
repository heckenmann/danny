import { recommendDownload } from './download-recommendation.mjs';

const button = document.querySelector('#recommended-download');
const card = document.querySelector('.release-card');
const chooser = card?.querySelector('.platform-chooser');
const inputs = Array.from(chooser?.querySelectorAll('input') ?? []);
const panels = Array.from(card?.querySelectorAll('.installer-panel') ?? []);
const placeholder = card?.querySelector('.platform-placeholder');
const platforms = Object.fromEntries(['windows', 'macos', 'linux'].map(system => [
    system, Array.from(document.querySelectorAll(`#latest-${system} a`), a => ({ url: a.href })),
]));

function pick(system) {
    for (const input of inputs) input.checked = input.value === system;
    for (const panel of panels) panel.hidden = panel.id !== 'latest-' + system;
    if (placeholder) placeholder.hidden = inputs.some(input => input.checked);
}

function platformAtHash(hash) {
    return panels.find(panel => '#' + panel.id === hash)?.id.slice('latest-'.length);
}

function updateButton(recommendation) {
    if (!button || !recommendation) return;
    button.querySelector('span').textContent = recommendation.label;
    button.href = recommendation.href;
}

const hints = navigator.userAgentData;
const basic = {
    platform: hints?.platform || navigator.platform,
    mobile: hints?.mobile,
    userAgent: navigator.userAgent,
    maxTouchPoints: navigator.maxTouchPoints,
};
const initial = recommendDownload({ platforms }, basic);
updateButton(initial);

// Show native keyboard-operable choices immediately, even when architecture hints are delayed.
if (chooser) {
    chooser.addEventListener('change', event => {
        if (inputs.includes(event.target)) pick(event.target.value);
    });
    function pickFromHash(hash) {
        const system = platformAtHash(hash);
        if (system) pick(system);
    }
    window.addEventListener('hashchange', () => pickFromHash(location.hash));
    button?.addEventListener('click', () => {
        const target = button.getAttribute('href');
        if (target?.startsWith('#')) pickFromHash(target);
    });
    pick(platformAtHash(location.hash) || platformAtHash(initial?.href));
    chooser.hidden = false;
}

// A later architecture hint may refine the link, but never changes the visitor's selection.
async function refineRecommendedInstaller() {
    try {
        const { architecture, bitness } = await hints?.getHighEntropyValues?.(['architecture', 'bitness']) ?? {};
        const recommendation = recommendDownload({ platforms }, { ...basic, architecture, bitness });
        updateButton(recommendation);
        for (const link of card?.querySelectorAll('.installer-link') ?? []) {
            if (link.href === recommendation?.href) link.classList.add('installer-primary');
        }
    } catch {
        // The platform picker and its links already work without the hint.
    }
}
void refineRecommendedInstaller();
