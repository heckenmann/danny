import { readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { buildReleaseCatalog } from './release-downloads.mjs';

const [destination, metadataFile] = process.argv.slice(2);
if (!destination) throw new Error('Expected the packaged website directory');

const systems = { windows: 'Windows', macos: 'macOS', linux: 'Linux' };

function installerLink({ url, label }, caption, primary = false) {
    return `<a class="installer-link${primary ? ' installer-primary' : ''}" href="${url}"><strong>${caption}</strong><span>${label}</span></a>`;
}

function systemInstallers(system, options) {
    if (system === 'windows') return installerLink(options[0], 'Download for Windows', true);
    if (system === 'macos') {
        return '<p>Choose your Mac’s chip. You can check it in About This Mac.</p><div class="installer-options">'
            + options.map(option => installerLink(option, option.label.startsWith('Intel')
                ? 'Download for Intel' : 'Download for Apple Silicon')).join('')
            + '</div>';
    }
    const appImage = options.find(option => option.url.endsWith('.AppImage'));
    const other = options.filter(option => option !== appImage);
    const alternatives = other.map(option => installerLink(option, option.url.endsWith('.deb')
        ? 'Debian / Ubuntu' : 'Fedora / RPM-based distributions')).join('');
    return (appImage ? installerLink(appImage, 'Download AppImage', true) : '')
        + (other.length ? appImage ? `<details class="other-packages"><summary>Other Linux packages</summary><div class="installer-options">${alternatives}</div></details>`
            : `<div class="installer-options">${alternatives}</div>` : '');
}

function releaseCard({ tag, notes, platforms }) {
    const choices = Object.entries(systems).filter(([system]) => platforms[system].length);
    const radios = choices.map(([system, label]) => `<label class="platform-choice"><input type="radio" name="download-platform" value="${system}" aria-controls="latest-${system}"><span>${label}</span></label>`);
    const panels = choices.map(([system, label]) => `<section class="installer-panel" id="latest-${system}" aria-labelledby="latest-${system}-title" tabindex="-1">
        <h4 id="latest-${system}-title">${label}</h4>
        ${systemInstallers(system, platforms[system])}
      </section>`);
    return `<section class="release-card" aria-labelledby="latest-release-title">
      <div class="release-card-header">
        <h3 id="latest-release-title">Danny ${tag}</h3>
        <span class="stable-release-label">Latest stable</span>
      </div>
      ${choices.length ? `<fieldset class="platform-chooser" hidden><legend>Choose an operating system</legend><div class="platform-options">${radios.join('')}</div></fieldset>
      <p class="platform-placeholder" hidden>Select an operating system to see its installers.</p>
      ${panels.join('\n      ')}` : '<p>No desktop installer was published for this release.</p>'}
      <a class="text-link release-notes" href="${notes}">Release notes</a>
    </section>`;
}

let latest;
if (metadataFile) {
    try {
        [latest] = buildReleaseCatalog(JSON.parse(await readFile(metadataFile, 'utf8')));
    } catch (error) {
        if (error.code !== 'ENOENT' && !(error instanceof SyntaxError)) throw error;
    }
}
const source = join(destination, 'index.html');
const html = await readFile(source, 'utf8');
if (html.split('<!-- generated-release-card -->').length !== 2) {
    throw new Error('Expected one release card marker in index.html');
}
const fallback = '<p><a class="button secondary" href="https://github.com/heckenmann/danny/releases/latest">View latest release on GitHub</a></p>';
await writeFile(source, html.replace('<!-- generated-release-card -->', latest ? releaseCard(latest) : fallback));
