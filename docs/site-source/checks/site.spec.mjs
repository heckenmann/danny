import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

const releaseApi = 'https://api.github.com/repos/heckenmann/danny/releases/latest';
const latestReleaseLink = 'https://github.com/heckenmann/danny/releases/latest';
const testRelease = (tag = 'v9.8.7') => ({
    tag_name: tag,
    draft: false,
    prerelease: false,
    assets: [
        'windows.msi', 'macos-arm64.dmg', 'macos-x64.dmg',
        'linux-appimage.AppImage', 'linux-deb.deb', 'linux-rpm.rpm',
    ].map(suffix => ({
        name: 'danny-' + suffix,
        size: 1024,
        state: 'uploaded',
        browser_download_url: 'https://github.com/heckenmann/danny/releases/download/' + tag + '/danny-' + suffix,
    })),
});
const mockRelease = page => page.route(releaseApi, route => route.fulfill({ json: testRelease() }));

const accessibilityTags = [
    'wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa',
];

async function assertLocalLinks(page, request, basePath) {
    const references = await page.evaluate(() => {
        const urls = [];
        for (const element of document.querySelectorAll('[href], [src], [srcset]')) {
            for (const attr of ['href', 'src']) {
                const value = element.getAttribute(attr);
                if (value) urls.push(new URL(value, document.baseURI).href);
            }
            const srcset = element.getAttribute('srcset');
            if (srcset) urls.push(...srcset.split(',').map(candidate =>
                new URL(candidate.trim().split(/\s+/)[0], document.baseURI).href
            ));
        }
        return [...new Set(urls)].filter(url => new URL(url).origin === location.origin);
    });
    for (const reference of references) {
        const url = new URL(reference);
        expect(url.pathname.startsWith(basePath), reference).toBe(true);
        if (url.hash) {
            const id = decodeURIComponent(url.hash.slice(1));
            expect(await page.evaluate(id => Boolean(document.getElementById(id)), id)).toBe(true);
        } else {
            const response = await request.get(url.href);
            expect(response.ok(), reference).toBe(true);
        }
    }
}

// Axe reports the decorative hero image as an indeterminate background.
// Measure the rendered background under the actual text ranges without the glyphs.
async function assertHeroContrast(page) {
    const textSelector = '#headline, .hero-content p, .hero-content .button';
    const textRanges = await page.locator(textSelector).evaluateAll(elements =>
        elements.flatMap(element => {
            const color = getComputedStyle(element).color;
            const range = document.createRange();
            range.selectNodeContents(element);
            return [...range.getClientRects()]
                .filter(rect => rect.width > 0 && rect.height > 0)
                .map(rect => ({ color, x: rect.x, y: rect.y, width: rect.width, height: rect.height }));
        })
    );
    const style = await page.addStyleTag({
        content: '.hero-content, .hero-content * { -webkit-text-fill-color: transparent !important; }',
    });
    const screenshot = await page.screenshot({ scale: 'css' });
    await style.evaluate(element => element.remove());
    const minimumContrast = await page.evaluate(async ({ png, textRanges }) => {
        const image = new Image();
        image.src = 'data:image/png;base64,' + png;
        await image.decode();
        const canvas = document.createElement('canvas');
        canvas.width = image.naturalWidth;
        canvas.height = image.naturalHeight;
        const context = canvas.getContext('2d');
        context.drawImage(image, 0, 0);

        function luminance(red, green, blue) {
            const linear = [red, green, blue].map(channel => {
                const normalized = channel / 255;
                return normalized <= 0.04045 ? normalized / 12.92 : ((normalized + 0.055) / 1.055) ** 2.4;
            });
            return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
        }

        let minimum = Infinity;
        for (const range of textRanges) {
            const rgb = range.color.match(/[\d.]+/g).slice(0, 3).map(Number);
            const foreground = luminance(...rgb);
            const pixels = context.getImageData(
                Math.floor(range.x), Math.floor(range.y),
                Math.ceil(range.width), Math.ceil(range.height),
            ).data;
            for (let i = 0; i < pixels.length; i += 4) {
                const background = luminance(pixels[i], pixels[i + 1], pixels[i + 2]);
                const contrast = (Math.max(foreground, background) + 0.05)
                    / (Math.min(foreground, background) + 0.05);
                minimum = Math.min(minimum, contrast);
            }
        }
        return minimum;
    }, { png: screenshot.toString('base64'), textRanges });
    expect(minimumContrast).toBeGreaterThanOrEqual(4.5);
}

for (const viewport of [
    { width: 1440, height: 900, density: 1 },
    { width: 320, height: 800, density: 2 },
    { width: 800, height: 900, density: 1 },
    { width: 1920, height: 1080, density: 2 },
    { width: 5120, height: 1440, density: 1 },
]) {
    test.describe(`${viewport.width}px at ${viewport.density}x`, () => {
        test.use({
            viewport: { width: viewport.width, height: viewport.height },
            deviceScaleFactor: viewport.density,
        });

        test('accessible page and expanded panel tour', async ({ page }) => {
            await page.goto('/danny/');
            await expect(page.getByRole('main')).toBeVisible();

            const scan = await new AxeBuilder({ page }).withTags(accessibilityTags).analyze();
            expect(scan.violations).toEqual([]);
            await assertHeroContrast(page);

            await page.locator('.more-panels > summary').click();
            await expect(page.locator('#panel-settings')).toBeVisible();
            const expandedScan = await new AxeBuilder({ page }).withTags(accessibilityTags).analyze();
            expect(expandedScan.violations).toEqual([]);

            // WCAG reflow: the page must fit even at a narrow 320 CSS pixel viewport.
            const hasOverflow = await page.evaluate(() =>
                document.documentElement.scrollWidth > document.documentElement.clientWidth
            );
            expect(hasOverflow).toBe(false);
        });

        test('images load at native proportions and local links resolve', async ({ page, request }) => {
            await page.goto('/danny/');
            await page.locator('.more-panels > summary').click();
            const images = page.locator('main img');
            for (const image of await images.all()) {
                await image.scrollIntoViewIfNeeded();
                await expect.poll(() => image.evaluate(img => img.complete && img.naturalWidth > 0)).toBe(true);
            }
            const screenshots = page.locator('.overview img, .panel img');
            await expect(screenshots).toHaveCount(10);
            for (const image of await screenshots.all()) {
                const dimensions = await image.evaluate(img => ({
                    ratioError: Math.abs(img.clientWidth / img.clientHeight - img.naturalWidth / img.naturalHeight),
                    renderedPixels: img.clientWidth * devicePixelRatio,
                    nativeWidth: img.naturalWidth,
                }));
                expect(dimensions.ratioError).toBeLessThan(0.02);
                expect(dimensions.renderedPixels).toBeLessThanOrEqual(dimensions.nativeWidth);
            }
            await assertLocalLinks(page, request, '/danny/');
        });
    });
}

test('keyboard navigation, skip link and reduced motion', async ({ page }) => {
    await page.goto('/danny/');
    await page.keyboard.press('Tab');
    const skip = page.getByRole('link', { name: 'Skip to main content' });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await page.keyboard.press('Enter');
    await expect(page.getByRole('main')).toBeFocused();

    await page.keyboard.press('Tab');
    await expect(page.locator('#recommended-download')).toBeFocused();
    const details = page.locator('.more-panels');
    const summary = details.locator('summary');
    await summary.focus();
    await page.keyboard.press('Enter');
    await expect(details).toHaveAttribute('open', '');
    await page.keyboard.press('Enter');
    await expect(details).not.toHaveAttribute('open', '');

    expect(await page.evaluate(() => getComputedStyle(document.documentElement).scrollBehavior)).toBe('auto');
});

test('high-contrast mode retains the brand and navigation', async ({ page }) => {
    await page.emulateMedia({ forcedColors: 'active' });
    await page.goto('/danny/');
    await expect(page.locator('.navigation .brand-name')).toBeVisible();
    await expect(page.locator('.hero-art')).toBeHidden();
    await expect(page.locator('#recommended-download')).toBeVisible();
    expect((await new AxeBuilder({ page }).withTags(accessibilityTags).analyze()).violations).toEqual([]);
});

test('metadata, sitemap and social image use the configured canonical URL', async ({ page, request }) => {
    await page.goto('http://127.0.0.1:4174/');
    await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
    await expect(page.locator('#recommended-download')).toHaveAttribute(
        'href', 'https://github.com/heckenmann/danny/releases/latest'
    );
    await assertLocalLinks(page, request, '/');

    const canonical = await page.locator('link[rel="canonical"]').getAttribute('href');
    expect(canonical).toMatch(/^https:\/\/.+\/$/);
    await expect(page.locator('meta[property="og:url"]')).toHaveAttribute('content', canonical);
    for (const selector of ['meta[property="og:image"]', 'meta[name="twitter:image"]']) {
        await expect(page.locator(selector)).toHaveAttribute('content', canonical + 'assets/social-preview.jpg');
    }
    const socialImage = await request.get('/danny/assets/social-preview.jpg');
    expect(socialImage.ok()).toBe(true);
    expect(socialImage.headers()['content-type']).toContain('image/jpeg');
    const sitemap = await request.get('/danny/sitemap.xml');
    expect(sitemap.ok()).toBe(true);
    expect(await sitemap.text()).toContain(`<loc>${canonical}</loc>`);
    const robots = await request.get('/danny/robots.txt');
    expect(await robots.text()).toContain(`Sitemap: ${canonical}sitemap.xml`);
});

test('legal pages are reachable and accessible at both hosting paths', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 800 });
    for (const home of ['/danny/', 'http://127.0.0.1:4174/']) {
        await page.goto(home);
        for (const [label, heading] of [
            ['Impressum', 'Legal notice'],
            ['Privacy / Datenschutz', 'Privacy policy'],
        ]) {
            await page.getByRole('link', { name: label, exact: true }).click();
            await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible();
            await expect(page.getByRole('link', { name: label, exact: true })).toHaveAttribute('aria-current', 'page');
            expect((await new AxeBuilder({ page }).withTags(accessibilityTags).analyze()).violations).toEqual([]);
            expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
            await expect.poll(() => page.locator('.navigation img').evaluate(img => img.complete && img.naturalWidth > 0)).toBe(true);
            await page.locator('.navigation .brand').click();
            await expect(page.getByRole('heading', { level: 1 })).toContainText('An AI workspace');
        }
    }
});

test('all download buttons open one accessible dialog without navigating or moving the page', async ({ page }) => {
    await mockRelease(page);
    await page.goto('/danny/');
    const dialog = page.getByRole('dialog', { name: 'Download Danny' });
    await expect(dialog).toBeHidden();
    await expect(page.locator('main .release-card')).toHaveCount(0);
    for (const trigger of await page.locator('[data-open-downloads]').all()) {
        await trigger.scrollIntoViewIfNeeded();
        const originalUrl = page.url();
        const y = await page.evaluate(() => window.scrollY);
        await trigger.click();
        await expect(dialog).toBeVisible();
        await expect(page).toHaveURL(originalUrl);
        await expect(dialog.getByRole('button', { name: 'Close downloads' })).toBeFocused();
        await expect(dialog.getByRole('link', { name: /Older releases on GitHub/ })).toBeVisible();
        await page.keyboard.press('Escape');
        await expect(dialog).toBeHidden();
        await expect(trigger).toBeFocused();
        expect(Math.abs(await page.evaluate(() => window.scrollY) - y)).toBeLessThan(3);
    }
    await page.locator('#recommended-download').click();
    expect((await new AxeBuilder({ page }).withTags(accessibilityTags).analyze()).violations).toEqual([]);
    await page.mouse.click(6, 6);
    await expect(dialog).toBeHidden();
});

test('GitHub Releases is a working fallback when JavaScript is disabled', async ({ browser }) => {
    const page = await browser.newPage({
        baseURL: 'http://127.0.0.1:4173', javaScriptEnabled: false, viewport: { width: 320, height: 800 },
    });
    try {
        const releases = 'https://github.com/heckenmann/danny/releases/latest';
        await page.route(releases, route => route.fulfill({ body: 'GitHub Releases fixture' }));
        await page.goto('/danny/');
        await expect(page.locator('#downloads')).toBeHidden();
        await page.locator('#recommended-download').click();
        await expect(page).toHaveURL(releases);
    } finally {
        await page.close();
    }
});

test('opening downloads preselects only the compatible platform and highlights an exact installer', async ({ browser }) => {
    const scenarios = [
        { platform: 'Windows', architecture: 'x86', bitness: '64', system: 'windows', suffix: 'windows.msi' },
        { platform: 'macOS', architecture: 'arm', bitness: '64', system: 'macos', suffix: 'macos-arm64.dmg' },
        { platform: 'macOS', architecture: 'x86', bitness: '64', system: 'macos', suffix: 'macos-x64.dmg' },
        { platform: 'macOS', architecture: '', bitness: '', system: 'macos' },
        { platform: 'Linux', architecture: 'x86', bitness: '64', system: 'linux' },
        { platform: 'Android', mobile: true },
    ];
    for (const scenario of scenarios) {
        const page = await browser.newPage({ baseURL: 'http://127.0.0.1:4173' });
        try {
            await mockRelease(page);
            // Deterministic browser hints exercise compatible and ambiguous architectures.
            await page.addInitScript(hints => {
                Object.defineProperty(navigator, 'userAgentData', {
                    configurable: true,
                    value: {
                        platform: hints.platform,
                        mobile: Boolean(hints.mobile),
                        getHighEntropyValues: async () => ({ architecture: hints.architecture, bitness: hints.bitness }),
                    },
                });
            }, scenario);
            await page.goto('/danny/');
            await page.locator('#recommended-download').click();
            const dialog = page.getByRole('dialog', { name: 'Download Danny' });
            await expect(dialog).toBeVisible();
            const choice = dialog.locator(`input[value="${scenario.system}"]`);
            await expect(dialog.getByRole('heading', { name: 'Danny v9.8.7' })).toBeVisible();
            if (scenario.system) {
                await expect(choice).toBeChecked();
                await expect(dialog.locator('#latest-' + scenario.system)).toBeVisible();
                if (scenario.suffix) {
                    const direct = dialog.locator(`a[href$="-${scenario.suffix}"]`).first();
                    await expect(direct).toHaveClass(/installer-primary/);
                }
            } else {
                await expect(dialog.locator('input:checked')).toHaveCount(0);
            }
        } finally {
            await page.close();
        }
    }
});

test('unknown platform can switch installers by keyboard without horizontal overflow', async ({ browser }) => {
    const page = await browser.newPage({ baseURL: 'http://127.0.0.1:4173', viewport: { width: 320, height: 800 } });
    try {
        await mockRelease(page);
        await page.addInitScript(() => {
            Object.defineProperty(navigator, 'userAgentData', { value: { platform: 'Unknown', mobile: false } });
        });
        await page.goto('/danny/#downloads');
        const card = page.locator('.release-card');
        await expect(card).toBeVisible();
        const windows = card.getByRole('radio', { name: 'Windows' });
        await expect(windows).not.toBeChecked();
        await windows.focus();
        await page.keyboard.press('Space');
        await expect(windows).toBeChecked();
        await expect(card.getByRole('link', { name: /Download for Windows/ })).toBeVisible();
        await page.keyboard.press('ArrowRight');
        await expect(card.getByRole('radio', { name: 'macOS' })).toBeChecked();
        await expect(card.getByRole('link', { name: /Apple Silicon/ })).toBeVisible();
        await expect(card.getByRole('link', { name: /Download for Intel/ })).toBeVisible();
        await expect(card.getByRole('link', { name: /Download for Windows/ })).not.toBeVisible();
        await page.keyboard.press('ArrowRight');
        await expect(card.getByRole('radio', { name: 'Linux' })).toBeChecked();
        await expect(card.getByRole('link', { name: /Download AppImage/ })).toBeVisible();
        await card.getByText('Other Linux packages').click();
        await expect(card.getByRole('link', { name: /Debian/ })).toBeVisible();
        expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);
    } finally {
        await page.close();
    }
});

test('delayed architecture hints do not block or replace a manual platform selection', async ({ browser }) => {
    const page = await browser.newPage({ baseURL: 'http://127.0.0.1:4173' });
    try {
        await mockRelease(page);
        await page.addInitScript(() => {
            Object.defineProperty(navigator, 'userAgentData', {
                value: {
                    platform: 'macOS',
                    mobile: false,
                    getHighEntropyValues: () => new Promise(resolve => {
                        window.completeArchitectureHint = () => resolve({ architecture: 'arm', bitness: '64' });
                    }),
                },
            });
        });
        await page.goto('/danny/#downloads');
        const card = page.locator('.release-card');
        await expect(card).toBeVisible();
        await expect(card.getByRole('radio', { name: 'macOS' })).toBeChecked();
        await card.locator('.platform-choice').filter({ hasText: 'Windows' }).click();
        await expect(card.getByRole('radio', { name: 'Windows' })).toBeChecked();
        await page.evaluate(() => window.completeArchitectureHint());
        await expect(card.locator('a[href$="-macos-arm64.dmg"]')).toHaveClass(/installer-primary/);
        await expect(card.getByRole('radio', { name: 'Windows' })).toBeChecked();
        await expect(card.getByRole('link', { name: /Download for Windows/ })).toBeVisible();
    } finally {
        await page.close();
    }
});

test('website visits do not initiate external requests or client-side storage', async ({ page, context }) => {
    const externalRequests = [];
    page.on('request', request => {
        if (new URL(request.url()).origin !== 'http://127.0.0.1:4173') {
            externalRequests.push(request.url());
        }
    });
    for (const path of ['', 'legal-notice.html', 'privacy.html']) {
        await page.goto('/danny/' + path);
        expect(await page.evaluate(() => ({
            local: localStorage.length,
            session: sessionStorage.length,
        }))).toEqual({ local: 0, session: 0 });
    }
    expect(await context.cookies()).toEqual([]);
    expect(externalRequests).toEqual([]);
});

test('ultrawide viewports do not enlarge the hero or site navigation', async ({ page }) => {
    await page.setViewportSize({ width: 1920, height: 1080 });
    await page.goto('/danny/');
    const layout = () => page.evaluate(() => {
        const rect = selector => document.querySelector(selector).getBoundingClientRect();
        const hero = rect('.hero');
        const navigation = rect('.navigation');
        const content = rect('.hero-content');
        return {
            heroWidth: hero.width,
            heroHeight: hero.height,
            heroCenterError: Math.abs(hero.left + hero.width / 2 - innerWidth / 2),
            navWidth: navigation.width,
            navHeight: navigation.height,
            contentWidth: content.width,
            titleSize: getComputedStyle(document.querySelector('#headline')).fontSize,
        };
    });
    const desktop = await layout();
    expect(desktop.heroWidth).toBeLessThanOrEqual(1536);
    expect(desktop.heroHeight).toBeLessThanOrEqual(640);
    expect(desktop.navWidth).toBeLessThanOrEqual(1440);
    for (const width of [2560, 3840, 5120]) {
        await page.setViewportSize({ width, height: 1440 });
        const wide = await layout();
        expect(wide.heroCenterError).toBeLessThan(1);
        expect(wide).toEqual({ ...desktop, heroCenterError: wide.heroCenterError });
    }
});

test('landing page reflows at the CSS viewport of 200% zoom', async ({ page }) => {
    // At 200% browser zoom, a 1280px window has a 640 CSS pixel layout viewport.
    await page.setViewportSize({ width: 640, height: 450 });
    await page.goto('/danny/');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('.hero .button.primary')).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(640);
    await page.getByRole('link', { name: 'Explore the workspace' }).click();
    await expect(page).toHaveURL(/#panels$/);
});

test('loads release JSON only on open and derives version and links from it', { tag: '@download-dialog' }, async ({ page }) => {
    let count = 0;
    let respond;
    await page.route(releaseApi, async route => {
        count++;
        await new Promise(resolve => { respond = resolve; });
        await route.fulfill({ json: testRelease('v8.7.6') });
    });
    await page.goto('/danny/');
    expect(count).toBe(0);
    await page.locator('#recommended-download').click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('status')).toHaveText('Loading the latest release…');
    await expect(dialog.locator('.installer-link')).toHaveCount(0);
    await expect.poll(() => count).toBe(1);
    respond();
    await expect(dialog.getByRole('heading', { name: 'Danny v8.7.6' })).toBeVisible();
    await expect(dialog.getByRole('link', { name: 'Release notes' })).toHaveAttribute('href',
        'https://github.com/heckenmann/danny/releases/tag/v8.7.6');
    // The fallback must disappear only after the actual installer links have been rendered.
    await expect(dialog.getByRole('link', { name: 'View latest release on GitHub' })).not.toBeVisible();
    await expect.poll(() => dialog.locator('.installer-link').evaluateAll(links => links.map(link => link.href)))
        .toEqual(testRelease('v8.7.6').assets.map(asset => asset.browser_download_url));
    await page.keyboard.press('Escape');
    await page.locator('#recommended-download').click();
    await expect(dialog.getByRole('heading', { name: 'Danny v8.7.6' })).toBeVisible();
    expect(count).toBe(1);
});

for (const [label, response] of [
    ['rate limited', { status: 403, json: { message: 'API rate limit exceeded' } }],
    ['malformed JSON', { status: 200, body: '{invalid' }],
    ['unreachable', null],
]) {
    test('keeps the latest-release link when the API is ' + label, { tag: '@download-dialog' }, async ({ page }) => {
        await page.route(releaseApi, route => response ? route.fulfill(response) : route.abort());
        await page.goto('/danny/');
        await page.locator('#recommended-download').click();
        const dialog = page.getByRole('dialog');
        await expect(dialog.getByRole('status')).toContainText('Could not load installers');
        const fallback = dialog.getByRole('link', { name: 'View latest release on GitHub' });
        await expect(fallback).toBeVisible();
        await expect(fallback).toHaveAttribute('href', latestReleaseLink);
        await expect(dialog.locator('.release-card')).toHaveCount(0);
    });
}
