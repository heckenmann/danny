import { readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { buildReleaseCatalog } from './release-downloads.mjs';

const [destination, metadataFile] = process.argv.slice(2);
if (!destination) throw new Error('Expected the packaged website directory');

function tableRows(rows) {
    return rows.map(({ tag, notes, platforms }, index) => {
        const choices = Object.entries(platforms).map(([system, options]) => {
            const target = index === 0 ? ` id="latest-${system}" tabindex="-1"` : '';
            const links = options.map(({ url, label }) => `<li><a href="${url}">${label}</a></li>`);
            return `<td${target}>${links.length ? `<ul>${links.join('')}</ul>` : 'Not available'}</td>`;
        });
        return `<tr><th scope="row"><a href="${notes}">${tag} release notes</a>${index === 0 ? ' (latest stable)' : ''}</th>${choices.join('')}</tr>`;
    }).join('\n');
}

let rows = [];
if (metadataFile) {
    try {
        rows = buildReleaseCatalog(JSON.parse(await readFile(metadataFile, 'utf8')));
    } catch (error) {
        if (error.code !== 'ENOENT' && !(error instanceof SyntaxError)) throw error;
    }
}
const table = rows.length ? `
<section class="release-table" aria-label="Release downloads" tabindex="0">
  <table>
    <caption class="sr-only">Stable releases and installer downloads</caption>
    <thead><tr><th scope="col">Version</th><th scope="col">Windows</th><th scope="col">macOS</th><th scope="col">Linux</th></tr></thead>
    <tbody>${tableRows(rows)}</tbody>
  </table>
</section>` : '';
const source = join(destination, 'index.html');
const html = await readFile(source, 'utf8');
if (html.split('<!-- generated-release-table -->').length !== 2) {
    throw new Error('Expected one release table marker in index.html');
}
await writeFile(source, html.replace(/^ *<!-- generated-release-table -->\n/m, table ? table.trimStart() + "\n" : ""));
