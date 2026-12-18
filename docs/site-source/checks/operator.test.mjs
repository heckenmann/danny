import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const source = fileURLToPath(new URL('../../site/', import.meta.url));
const renderer = fileURLToPath(new URL('../render-operator.mjs', import.meta.url));
const sample = {
    OPERATOR_NAME: 'Example <Operator> & Co.',
    OPERATOR_STREET: 'Example Street 1',
    OPERATOR_CITY: '00000 Example City',
    OPERATOR_EMAIL: 'operator+test@example.invalid',
};

function render(t, overrides = {}) {
    const directory = mkdtempSync(join(fileURLToPath(new URL('../../../build/', import.meta.url)), 'pages-operator-'));
    t.after(() => rmSync(directory, { recursive: true, force: true }));
    for (const file of ['legal-notice.html', 'privacy.html']) {
        cpSync(join(source, file), join(directory, file));
    }
    const environment = { ...process.env };
    for (const key of [...Object.keys(sample), 'PAGES_REQUIRE_OPERATOR']) {
        delete environment[key];
    }
    const result = spawnSync(process.execPath, [renderer, directory], {
        env: { ...environment, ...overrides },
        encoding: 'utf8',
    });
    return { result, read: file => readFileSync(join(directory, file), 'utf8') };
}

test('unconfigured preview receives non-personal sample data', t => {
    const { result, read } = render(t);
    assert.equal(result.status, 0, result.stderr);
    assert.match(read('legal-notice.html'), /Example Operator/);
    assert.doesNotMatch(read('privacy.html'), /\{\{OPERATOR_/);
});

test('production requires all operator fields', t => {
    const { result } = render(t, { ...sample, OPERATOR_STREET: '', PAGES_REQUIRE_OPERATOR: 'true' });
    assert.notEqual(result.status, 0);
    assert.match(result.stderr, /OPERATOR_STREET/);
});

test('operator information is escaped in both pages and mail links', t => {
    const { result, read } = render(t, { ...sample, PAGES_REQUIRE_OPERATOR: 'true' });
    assert.equal(result.status, 0, result.stderr);
    for (const file of ['legal-notice.html', 'privacy.html']) {
        const html = read(file);
        assert.match(html, /Example &lt;Operator&gt; &amp; Co\./);
        assert.match(html, /mailto:operator%2Btest@example\.invalid/);
        assert.doesNotMatch(html, /\{\{OPERATOR_/);
    }
});
