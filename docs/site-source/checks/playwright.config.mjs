import { defineConfig } from '@playwright/test';

export default defineConfig({
    testDir: '.',
    testMatch: '**/*.spec.mjs',
    outputDir: '../../../build/pages-test-results',
    use: {
        baseURL: 'http://127.0.0.1:4173',
        reducedMotion: 'reduce',
        trace: 'retain-on-failure',
    },
    projects: [
        { name: 'chromium', use: { browserName: 'chromium' } },
        { name: 'firefox-downloads', grep: /@download-dialog/, use: { browserName: 'firefox' } },
    ],
    webServer: [
        {
            command: 'http-server ../../../build/pages -a 127.0.0.1 -p 4173 -c-1',
            url: 'http://127.0.0.1:4173/danny/',
            reuseExistingServer: false,
        },
        {
            command: 'http-server ../../../build/pages/danny -a 127.0.0.1 -p 4174 -c-1',
            url: 'http://127.0.0.1:4174/',
            reuseExistingServer: false,
        },
    ],
    reporter: 'list',
});
