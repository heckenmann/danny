# Project website source

Issue #652. The deployable website lives in [../site](../site/index.html).
This directory contains editing sources and is excluded from the Pages artifact.

## Preview

Run `bash docs/site-source/prepare-pages.sh` and serve `build/pages/danny/`
with a local static HTTP server. The prepared legal pages use fictional
operator details unless all operator fields are supplied. The source HTML
contains operator template markers.

The Pages workflow checks out Git LFS objects, stages the website in
`build/pages/danny`, copies the canonical logos from `branding/` into its
assets, and adjusts the logo URLs for the project path or domain root.
It generates the canonical page metadata, sitemap, and robots file using
the configured Pages base URL (normalized to HTTPS even before GitHub
issues a certificate), with
`https://danny.heckenmann.de/` as the default canonical URL.

The GitHub repository is configured for Pages via GitHub Actions and the
custom domain `danny.heckenmann.de`. The `github-pages` deployment
environment allows only `master`.
Pull requests validate the site without publishing an artifact. Deployment
requires the website workflow to be merged into `master`. Before launching,
the DNS zone needs a CNAME record for `danny` pointing to
`heckenmann.github.io.`. Enable HTTPS enforcement in the repository once
GitHub provisions the certificate, and publish a Danny release. The workflow
reads the configured domain and does not modify DNS.

## Download modal

Opening the download modal requests the public GitHub Latest Release API.
The browser renders only validated installers for that release. A failed
request or disabled JavaScript leaves a direct link to Latest Release.
The Pages build does not request release metadata or run on a daily schedule.

## Validation

The website's development checks use Node.js 24 and the locked dependencies
in `checks/`. The GitHub Actions workflow runs the same commands as the
local checks. The browser and its generated reports are build outputs.

```bash
bash docs/site-source/prepare-pages.sh
npm --prefix docs/site-source/checks ci --ignore-scripts
npm --prefix docs/site-source/checks run check:operator
npm --prefix docs/site-source/checks run check:html
PLAYWRIGHT_BROWSERS_PATH="$PWD/build/pages-test-browsers" \
  npm --prefix docs/site-source/checks exec -- playwright install chromium
PLAYWRIGHT_BROWSERS_PATH="$PWD/build/pages-test-browsers" \
  npm --prefix docs/site-source/checks test
```

HTML Validate checks the generated document. Playwright checks local links
and responsive image sizes at the project subpath and domain root, validates
the SEO metadata, and exercises keyboard navigation and the expandable panel
tour. Axe checks automatically detectable WCAG 2.2 A/AA violations at narrow,
desktop, HiDPI and ultrawide viewports, including forced-color mode.
A rendered-pixel check verifies that hero text maintains at least 4.5:1
contrast against the decorative background. Automated checks supplement
manual review and do not establish complete WCAG conformance.

## Artwork

`danny-universe.blend` contains the editable scene made from the Danny SVG.
The background, geometry, reflections and lighting were created in Blender.
The seven engraved panel symbols are adapted from the Apache-2.0 licensed
Compose Material Icons 1.7.3 vector paths. The original copyright and license
are embedded in the Blender Text datablock and reproduced in
[asset-notices.txt](../site/asset-notices.txt).

Render the active camera at frame 1 in Cycles. The saved scene uses a
5120 × 2160 base resolution at 200%, producing a 10240 × 4320 master.
The final settings use 256 samples, adaptive sampling with a minimum of
64 samples and a noise threshold of 0.005, a one-pixel Blackman–Harris
filter, and high-quality OpenImageDenoise with albedo and normal passes.
The master is a 16-bit RGB PNG. Enable the available GPU compute backend
in Blender's preferences when rendering on a supported GPU.

Generate every desktop WebP directly from this master using a Lanczos
resize, 8-bit RGB output and lossless WebP encoding. Desktop widths are
960, 1920, 3840, 5120 and 10240 pixels. Generate the compact versions
at 900, 1800 and 3600 pixels wide from a 5200 × 4320 crop at offset
+4500+0. The browser selects an image based on the displayed width and
device pixel ratio. Keep the master in an ignored build directory and
update the responsive images together when the scene changes.
The SVG favicon uses the canonical application icon.

`social-preview.jpg` is a 1200 × 630 social sharing and README image derived from the
same Blender artwork and the canonical Smile wordmark, with rasterized
Noto Sans lettering. It is stored through Git LFS.

The header and footer use the [Smile wordmark](../../branding/danny-wordmark.svg).
Keep its first two paths (the D and the faceted star) identical to the
[application icon](../../branding/danny.svg).
The third path contains the hand-drawn lowercase letters.

## Screenshots and provider information

The screenshots were captured from the Danny development branch using Compose
Hot Reload MCP, an isolated demo database, and a JVM device scale of 2.
The workspace overview is 3752 × 1972 pixels, and the panel crops are
1710 × 1376 pixels. Export the native PNG captures as lossless WebP without
resizing. The Files screenshot is cropped to 1710 × 1280 pixels to exclude
the local workspace path. The page scales the images proportionally and links
to the full-resolution copies.

The demo uses dark appearance, a sample pending todo and an editable project
launch mind map with four branches. No inference provider account was
configured. The latest published release at capture time was v0.1.7, before the rename.
The page labels the screenshots as a development preview. Refresh them from the
actual published Danny package before public launch.

Provider support was checked against v0.1.7's README and setup guide. When
preparing a new release, compare the released tag's setup guide, panel inventory
and provider configuration against the landing page. Update the version note,
panel information and demo captures if they differ.

Binary artwork and screenshots are stored through Git LFS.

### Legal pages

The footer links to `legal-notice.html` and `privacy.html`. The operator supplied the public contact information. Configure the following repository Actions secrets in Settings → Secrets and variables → Actions before deploying:

| Secret | Value |
| --- | --- |
| `OPERATOR_NAME` | Full legal name |
| `OPERATOR_STREET` | Street and house number |
| `OPERATOR_CITY` | Postal code and city |
| `OPERATOR_EMAIL` | Public contact email address |

Production preparation rejects missing or invalid values. The workflow renders the public information into the Pages artifact; the original templates and pull-request builds contain no personal operator details. The operator is located in Germany.

Before publishing, confirm any additional DDG disclosures and review the hosting assessment below. Confirm the actual deployed website’s HTTPS and storage behavior. Do not commit private personal information into the public repository.

Hosting review (2026-12-18):

- GitHub documents security-related IP logging for all Pages visitors. Its
  General Privacy Statement describes its controller activities and general
  retention criteria, without a specific Pages log retention period.
- The [published GitHub DPA scope](https://github.com/customer-terms) lists
  Enterprise Cloud, Enterprise, Teams and Copilot. The public personal Pages
  repository cannot be assumed to have an Article 28 agreement under those terms.
  The [BayLDA guidance on static website hosting](https://www.lda.bayern.de/media/veroeffentlichungen/FAQ_Hosting_keine_Auftragsverarbeitung.pdf), still linked from its [processor guidance](https://www.lda.bayern.de/de/thema_auftragsverarbeitung.html), supports assessing hosting as independent processing when visitor data stays with the host for security and no tracking occurs. Danny uses static pages without forms, analytics or visitor logs. On these conditions an Article 28 agreement is likely unnecessary for delivery and security logging. Reassess if the hosting configuration or data flows change. The exact Pages retention period is not publicly documented.
- GitHub declares participation in the EU–US Data Privacy Framework and use of
  standard contractual clauses for relevant transfers. The active certification
  and coverage of the specific hosting arrangement require confirmation.
- The privacy notice reflects documented facts. The BayLDA interpretation supports the current static architecture; it is not a Pages-specific ruling by the competent Rhineland-Palatinate authority.

Article 13 GDPR review:

- The privacy notice identifies the controller and contact, purposes and
  legal bases, recipients, transfer safeguards and retention criteria,
  voluntary provision and its consequences, rights including Article 21,
  automated decisions and the competent supervisory authority.
- On 2026-12-18, public MX records for the project email domain pointed to
  `mx01.mail.icloud.com` and `mx02.mail.icloud.com`. The notice describes
  Apple as the mail delivery provider and links its published privacy and
  transfer information. The mailbox's actual forwarding, retention and
  contractual arrangements cannot be verified from DNS alone.
- The email retention policy in the notice requires the operator to delete
  resolved correspondence when no legitimate retention purpose remains.
- Sources: [GDPR Article 13](https://eur-lex.europa.eu/legal-content/ENG/ALL/?uri=celex%3A32016R0679),
  [Rhineland-Palatinate transparency guidance](https://www.datenschutz.rlp.de/themen/informationspflichten-und-auskunftsrechte),
  [Apple privacy policy](https://www.apple.com/legal/privacy/en-ww/).
- The privacy notice is also available in German on the same page. This
  supports the language and accessibility principle in Article 12 GDPR
  for German-speaking visitors. Update both language sections together.
