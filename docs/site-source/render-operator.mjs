import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const destination = process.argv[2];
const fields = {
    OPERATOR_NAME: 'Example Operator',
    OPERATOR_STREET: 'Example Street 1',
    OPERATOR_CITY: '00000 Example City',
    OPERATOR_EMAIL: 'operator@example.invalid',
};
const required = process.env.PAGES_REQUIRE_OPERATOR === 'true';
const configured = Object.keys(fields).some(key => Boolean(process.env[key]));

for (const [key, example] of Object.entries(fields)) {
    const value = required || configured ? process.env[key]?.trim() : example;
    if (!value || /[\r\n\x00-\x1f\x7f]/.test(value)) {
        throw new Error(`Missing or invalid Pages operator field: ${key}`);
    }
    fields[key] = value;
}

if (!/^[a-zA-Z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+$/.test(fields.OPERATOR_EMAIL)) {
    throw new Error('Invalid Pages operator email');
}

fields.OPERATOR_EMAIL_URI = fields.OPERATOR_EMAIL.split('@').map(encodeURIComponent).join('@');

function escapeHtml(value) {
    return value.replace(/[&<>"']/g, character => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
    })[character]);
}

for (const file of ['legal-notice.html', 'privacy.html']) {
    const path = join(destination, file);
    const template = readFileSync(path, 'utf8');
    const rendered = template.replace(/\{\{(OPERATOR_[A-Z_]+)\}\}/g, (_, key) => {
        if (!Object.hasOwn(fields, key)) {
            throw new Error(`Unknown operator template field: ${key}`);
        }
        return escapeHtml(fields[key]);
    });
    writeFileSync(path, rendered);
}
