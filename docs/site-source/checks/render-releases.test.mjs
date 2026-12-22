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

test('renders release links without JavaScript and reserves recommendation targets for latest stable', async t => {
    const html = await render(t, JSON.stringify([
        version('v0.1.8', 'danny-windows.msi'),
        version('v0.1.9'),
        { ...version('v0.2.0'), prerelease: true },
    ]));
    assert.match(html, /<th scope="col">Windows<\/th><th scope="col">macOS<\/th><th scope="col">Linux<\/th>/);
    assert.match(html, /v0\.1\.9 release notes<\/a> \(latest stable\)/);
    assert.match(html, /id="latest-windows" tabindex="-1">Not available<\/td>/);
    assert.equal(html.match(/id="latest-windows"/g).length, 1);
    assert.ok(html.includes(releaseRoot + 'download/v0.1.8/danny-windows.msi'));
    assert.doesNotMatch(html, /v0\.2\.0|generated-release-table/);
});

test('missing or malformed public catalog keeps the release-page link usable', async t => {
    for (const metadata of [undefined, '{invalid']) {
        const html = await render(t, metadata);
        assert.match(html, /id="recommended-download" href="#downloads"/);
        assert.ok(html.includes(`href="${releaseRoot.slice(0, -1)}"`));
        assert.doesNotMatch(html, /class="release-table"|generated-release-table/);
    }
});
