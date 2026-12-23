import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

const run = promisify(execFile);
const renderer = fileURLToPath(new URL('../render-releases.mjs', import.meta.url));
const template = await readFile(new URL('../../site/index.html', import.meta.url), 'utf8');
const releaseRoot = 'https://github.com/heckenmann/danny/releases/';
const version = (tag, name) => ({
    tag_name: tag,
    draft: false,
    prerelease: false,
    assets: name ? [{
        name,
        size: 1024,
        state: 'uploaded',
        browser_download_url: releaseRoot + 'download/' + tag + '/' + name,
    }] : [],
});

async function render(t, metadata) {
    const directory = await mkdtemp(join(tmpdir(), 'danny-release-render-'));
    t.after(() => rm(directory, { recursive: true, force: true }));
    const html = join(directory, 'index.html');
    const input = join(directory, 'releases.json');
    await writeFile(html, template);
    if (metadata !== undefined) await writeFile(input, metadata);
    await run(process.execPath, [renderer, directory, input]);
    return readFile(html, 'utf8');
}

test('renders only the latest stable release and never falls back to an older installer', async t => {
    const html = await render(t, JSON.stringify([
        version('v0.1.8', 'danny-windows.msi'),
        version('v0.1.9', 'danny-linux-appimage.AppImage'),
        { ...version('v0.2.0'), prerelease: true },
    ]));
    assert.match(html, /Danny v0\.1\.9<\/h3>/);
    assert.ok(html.includes(releaseRoot + 'download/v0.1.9/danny-linux-appimage.AppImage'));
    assert.match(html, /id="latest-linux"/);
    assert.doesNotMatch(html, /v0\.1\.8|v0\.2\.0|id="latest-windows"|<table|generated-release-card/);
});

test('latest release without installers still shows its notes without a broken control', async t => {
    const html = await render(t, JSON.stringify([version('v0.1.9')]));
    assert.match(html, /No desktop installer was published/);
    assert.match(html, /v0\.1\.9">Release notes/);
    assert.doesNotMatch(html, /class="platform-chooser"/);
});

test('missing or malformed public catalog keeps the release-page link usable', async t => {
    for (const metadata of [undefined, '{invalid']) {
        const html = await render(t, metadata);
        assert.match(html, /View latest release on GitHub/);
        assert.ok(html.includes(`href="${releaseRoot.slice(0, -1)}"`));
        assert.doesNotMatch(html, /class="release-card"|generated-release-card/);
    }
});
