import { recommendDownload } from './download-recommendation.mjs';

const button = document.querySelector('#recommended-download');
const platforms = Object.fromEntries(['windows', 'macos', 'linux'].map(system => [
    system, Array.from(document.querySelectorAll(`#latest-${system} a`), a => ({ url: a.href })),
]));
const hints = navigator.userAgentData;
let cpu = {};
try {
    cpu = await hints?.getHighEntropyValues?.(['architecture', 'bitness']) ?? {};
} catch {
    // When local hints are unavailable, retain the platform choices.
}
const recommendation = recommendDownload({ platforms }, {
    platform: hints?.platform || navigator.platform,
    mobile: hints?.mobile,
    userAgent: navigator.userAgent,
    architecture: cpu.architecture,
    bitness: cpu.bitness,
    maxTouchPoints: navigator.maxTouchPoints,
});
if (button && recommendation) {
    button.querySelector('span').textContent = recommendation.label;
    button.href = recommendation.href;
}
