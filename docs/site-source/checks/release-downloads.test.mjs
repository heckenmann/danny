import assert from 'node:assert/strict';
import test from 'node:test';
import { parseLatestRelease } from '../../site/release-downloads.mjs';

const root = 'https://github.com/heckenmann/danny/releases/';
const release = (tag, files, flags = {}) => ({
    draft: false,
    prerelease: false,
    tag_name: tag,
    assets: files.map(name => ({
        name, size: 100, state: 'uploaded', browser_download_url: root + 'download/' + tag + '/' + name,
    })),
    ...flags,
});

test('maps all six installers and supports pre-rename release assets', () => {
    const current = parseLatestRelease(release('v0.1.8', [
        'danny-linux-rpm.rpm', 'danny-linux-deb.deb', 'danny-linux-appimage.AppImage',
        'danny-macos-x64.dmg', 'danny-macos-arm64.dmg', 'danny-windows.msi',
    ]));
    assert.equal(current.notes, root + 'tag/v0.1.8');
    assert.deepEqual(Object.values(current.platforms).map(group => group.map(x => x.label)), [
        ['MSI (x64)'], ['Apple Silicon (ARM64)', 'Intel (x64)'], ['AppImage (x64)', 'DEB (x64)', 'RPM (x64)'],
    ]);
    const old = parseLatestRelease(release('v0.1.7', ['visual-agent-windows.msi']));
    assert.equal(old.platforms.windows[0].url, root + 'download/v0.1.7/visual-agent-windows.msi');
    assert.deepEqual(old.platforms.macos, []);
});

test('excludes untrusted, incomplete and unexpected assets', () => {
    const partial = release('v0.1.10', ['danny-windows.msi', 'danny-macos-x64.dmg', 'danny-linux-rpm.rpm', 'extra.exe']);
    partial.assets[0].browser_download_url = 'https://invalid.example/download';
    partial.assets[1].state = 'new';
    partial.assets[2].size = 0;
    assert.deepEqual(parseLatestRelease(partial).platforms, { windows: [], macos: [], linux: [] });
});

test('rejects invalid metadata, drafts, prereleases and unsafe tags', () => {
    for (const invalid of [
        null, [], { message: 'Unavailable' }, release('v0.1.11', [], { draft: true }),
        release('v0.1.12', [], { prerelease: true }), release('v0.1.13-rc1', []),
        release('v1.2.3" onclick="alert(1)', []),
    ]) assert.equal(parseLatestRelease(invalid), null);
});
