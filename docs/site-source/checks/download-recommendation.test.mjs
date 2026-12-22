import assert from 'node:assert/strict';
import test from 'node:test';
import { recommendDownload } from '../../site/download-recommendation.mjs';

const root = 'https://github.com/heckenmann/danny/releases/download/v0.1.8/danny-';
const options = (...names) => names.map(name => ({ url: root + name }));
const latest = { platforms: {
    windows: options('windows.msi'),
    macos: options('macos-arm64.dmg', 'macos-x64.dmg'),
    linux: options('linux-deb.deb'),
} };

test('offers a direct, matching installer when OS and architecture are known', () => {
    for (const [platform, architecture, name] of [
        ['Windows', 'x86', 'windows.msi'],
        ['macOS', 'x86', 'macos-x64.dmg'],
        ['macOS', 'arm', 'macos-arm64.dmg'],
    ]) {
        assert.deepEqual(recommendDownload(latest, { platform, architecture, bitness: '64' }), {
            label: 'Download for ' + platform,
            href: root + name,
        });
    }
});

test('opens choices instead of guessing architecture, Linux package or a missing installer', () => {
    assert.equal(recommendDownload(latest, { platform: 'Win32' }).href, '#latest-windows');
    assert.equal(recommendDownload(latest, { platform: 'Linux x86_64' }).href, '#latest-linux');
    assert.equal(recommendDownload(latest, { platform: 'MacIntel' }).href, '#latest-macos');
    const withoutIntel = { platforms: { ...latest.platforms, macos: options('macos-arm64.dmg') } };
    assert.equal(recommendDownload(withoutIntel, {
        platform: 'macOS', architecture: 'x86', bitness: '64',
    }).href, '#latest-macos');
});

test('leaves the generic download link in place for unsupported devices or missing data', () => {
    for (const [catalog, hints] of [
        [null, { platform: 'Win32' }],
        [latest, { platform: 'Haiku' }],
        [latest, { platform: 'Linux', mobile: true }],
        [latest, { platform: 'Linux', userAgent: 'Android' }],
        [latest, { platform: 'MacIntel', userAgent: 'iPad' }],
        [{ platforms: { ...latest.platforms, windows: [] } }, { platform: 'Windows' }],
    ]) {
        assert.equal(recommendDownload(catalog, hints), null);
    }
});
