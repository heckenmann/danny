// Interpret public release metadata and expose only known, uploaded assets.
const releaseRoot = 'https://github.com/heckenmann/danny/releases/';
const stableVersion = /^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;
const installerSlots = {
    windows: [['windows.msi', 'MSI (x64)']],
    macos: [['macos-arm64.dmg', 'Apple Silicon (ARM64)'], ['macos-x64.dmg', 'Intel (x64)']],
    linux: [['linux-appimage.AppImage', 'AppImage (x64)'], ['linux-deb.deb', 'DEB (x64)'], ['linux-rpm.rpm', 'RPM (x64)']],
};

function installerOptions(assets, suffix, label, tag) {
    for (const prefix of ['danny-', 'visual-agent-']) {
        const name = prefix + suffix;
        const url = releaseRoot + 'download/' + tag + '/' + name;
        if (assets.some(asset => asset?.state === 'uploaded' && asset.size > 0
            && asset.name === name && asset.browser_download_url === url)) {
            return { label, url };
        }
    }
    return null;
}

export const latestReleaseApi = 'https://api.github.com/repos/heckenmann/danny/releases/latest';

export function parseLatestRelease(release) {
    if (!release || release.draft !== false || release.prerelease !== false
        || typeof release.tag_name !== 'string' || !Array.isArray(release.assets)) return null;
    const tag = release.tag_name;
    if (!stableVersion.test(tag)) return null;
    const platforms = Object.fromEntries(Object.entries(installerSlots).map(([system, slots]) => [
        system, slots.map(([suffix, label]) => installerOptions(release.assets, suffix, label, tag)).filter(Boolean),
    ]));
    return { tag, notes: releaseRoot + 'tag/' + tag, platforms };
}

export async function fetchLatestRelease() {
    const response = await fetch(latestReleaseApi, {
        credentials: 'omit',
        referrerPolicy: 'no-referrer',
        redirect: 'error',
        signal: AbortSignal.timeout(6000),
    });
    if (!response.ok) throw new Error('Latest release unavailable');
    const release = parseLatestRelease(await response.json());
    if (!release) throw new Error('Invalid latest release metadata');
    return release;
}
