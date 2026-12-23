// Build public installer choices without sending requests from visitors' browsers.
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

function orderVersions(a, b) {
    for (let i = 0; i < a.version.length; i++) {
        const x = a.version[i];
        const y = b.version[i];
        if (x !== y) return y.length - x.length || (y > x ? 1 : -1);
    }
    return 0;
}

export function buildReleaseCatalog(metadata) {
    if (!Array.isArray(metadata)) return [];
    return metadata.flatMap(release => {
        if (!release || release.draft !== false || release.prerelease !== false
            || typeof release.tag_name !== 'string' || !Array.isArray(release.assets)) return [];
        const tag = release.tag_name;
        const match = stableVersion.exec(tag);
        if (!match) return [];
        const platforms = Object.fromEntries(Object.entries(installerSlots).map(([system, slots]) => [
            system, slots.map(([suffix, label]) => installerOptions(release.assets, suffix, label, tag)).filter(Boolean),
        ]));
        return [{ tag, version: match.slice(1), notes: releaseRoot + 'tag/' + tag, platforms }];
    }).sort(orderVersions).map(({ tag, notes, platforms }) => ({ tag, notes, platforms }));
}
