import assert from 'node:assert/strict';
import test from 'node:test';
import { buildReleaseCatalog } from '../release-downloads.mjs';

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

test('maps all six installers and supports pre-rename releases', () => {
    const [current, old] = buildReleaseCatalog([
        release('v0.1.7', ['visual-agent-windows.msi']),
        release('v0.1.8', [
            'danny-linux-rpm.rpm', 'danny-linux-deb.deb', 'danny-linux-appimage.AppImage',
            'danny-macos-x64.dmg', 'danny-macos-arm64.dmg', 'danny-windows.msi',
        ]),
    ]);
    assert.equal(current.notes, root + 'tag/v0.1.8');
    assert.deepEqual(Object.values(current.platforms).map(group => group.map(x => x.label)), [
        ['MSI (x64)'], ['Apple Silicon (ARM64)', 'Intel (x64)'], ['AppImage (x64)', 'DEB (x64)', 'RPM (x64)'],
    ]);
    assert.equal(old.platforms.windows[0].url, root + 'download/v0.1.7/visual-agent-windows.msi');
    assert.deepEqual(old.platforms.macos, []);
});

test('excludes prereleases, drafts and untrusted or not yet uploaded assets', () => {
    const partial = release('v0.1.10', ['danny-windows.msi', 'danny-macos-x64.dmg', 'danny-linux-rpm.rpm']);
    partial.assets[0].browser_download_url = 'https://invalid.example/download';
    partial.assets[1].state = 'new';
    partial.assets[2].size = 0;
    const entries = buildReleaseCatalog([
        release('v0.1.9', ['danny-windows.msi']),
        null,
        release('v0.1.11', [], { draft: true }),
        release('v0.1.12', [], { prerelease: true }),
        release('v0.1.13-rc1', []),
        partial,
    ]);
    assert.deepEqual(entries.map(row => row.tag), ['v0.1.10', 'v0.1.9']);
    assert.deepEqual(entries[0].platforms, { windows: [], macos: [], linux: [] });
});

test('supports an unavailable or empty release index', () => {
    for (const invalid of [null, [], { message: 'Unavailable' }]) {
        assert.deepEqual(buildReleaseCatalog(invalid), []);
    }
});
