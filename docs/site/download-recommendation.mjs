const platforms = {
    windows: 'Windows',
    macos: 'macOS',
    linux: 'Linux',
};

function normalizeSystem(platform) {
    switch (platform) {
        case 'Windows': case 'Win32': case 'Win64': return 'windows';
        case 'macOS': case 'MacIntel': case 'MacPPC': return 'macos';
        case 'Linux': case 'Linux x86_64': case 'Linux aarch64': return 'linux';
        default: return null;
    }
}

export function recommendDownload(latest, { platform, mobile, userAgent = '', architecture, bitness, maxTouchPoints = 0 }) {
    const system = normalizeSystem(platform);
    if (!latest || !system || mobile || /Android|iPhone|iPad|iPod|Mobile/i.test(userAgent)) return null;
    if (system === 'macos' && maxTouchPoints > 1) return null;
    const choices = latest.platforms[system];
    if (!choices.length) return null;

    let expectedName;
    if (system === 'windows' && architecture === 'x86' && bitness === '64') {
        expectedName = 'windows.msi';
    } else if (system === 'macos' && bitness === '64') {
        if (architecture === 'x86') expectedName = 'macos-x64.dmg';
        if (architecture === 'arm') expectedName = 'macos-arm64.dmg';
    }
    const match = expectedName && choices.find(choice => choice.url.endsWith('-' + expectedName));
    return match
        ? { label: 'Download for ' + platforms[system], href: match.url }
        : { label: 'Choose a ' + platforms[system] + ' download', href: '#latest-' + system };
}
