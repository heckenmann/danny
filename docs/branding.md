# Danny logo

The **F2 Facette** mark combines Danny’s handwritten initial with an eye.
The space inside the D forms the eye, with a four-point star at its center.

## Origin and evolution

The original [logo brief](https://github.com/heckenmann/danny/issues/476)
called for a simple way to express visual perception and intelligent
collaboration. [PR #478](https://github.com/heckenmann/danny/pull/478)
introduced an almond-shaped eye with a star in place of the pupil. A diagonal
cut separated the star’s right tip, giving the mark its distinctive facet.

When the [project was renamed Danny](https://github.com/heckenmann/danny/pull/729),
the eye provided a starting point for the new initial. A first sketch with
a straight stem and a rounded bowl looked too much like a bullet. Tilting
the stem and varying the width of the stroke gave the D a handwritten shape.
The eye moved inside the letter, while the star and colors stayed familiar.

The Danny logo variants were drawn as SVG paths with AI assistance. The
[asset provenance record](licensing/project-assets.md) documents the source
artwork, revisions and file hashes.

## Symbolism

| Element | Intended association |
| --- | --- |
| Handwritten D | Danny’s initial and the personal touch of a signature |
| Eye | Paying attention to what the user sees and understanding the task |
| Four-point star | The moment an observation becomes an idea or insight |
| Detached facet | An individual point of view and the possibility of seeing a problem from another angle |

## Brand personality

Danny should feel attentive, approachable and precise. The changing stroke
width gives the initial the warmth of handwriting. The clean diagonal cut
adds a small detail that rewards a closer look. Lavender suggests creativity
and friendliness, while the dark charcoal tile gives the mark a calm setting.

## Design philosophy

Let the same outline do two jobs. Its outer edge defines the D and its inner
edge defines the eye. Keep the slant, the tapered entry at the upper left
and the short exit stroke at the base. Leave enough space around the star
for the eye to remain visible in a single color. At small sizes, simplify
the facet first so the letter and eye stay legible together.

## Canonical SVG artwork

The repository-level `branding/` directory owns the shared logo sources.
The [Smile wordmark](../branding/danny-wordmark.svg) extends the original D
and star with hand-drawn lowercase letters and a curved, smiling y.
The website and application build consume these central sources.

The primary artwork is
`branding/danny.svg` with a 512 × 512 viewBox.
The icon uses Material3 dark primary **#D0BCFF** over dark surface **#141218**.
The foreground and tile have a contrast ratio of 10.9 to 1. Keep the dark
tile on both light and dark surfaces.

For 16 and 24 px launcher icons, Gradle uses `branding/danny-small.svg`.
This optical size gives the D a heavier stroke and joins the right tip to
the star because the gap would be narrower than a pixel. Use the primary
artwork from 32 px up. Preserve both 512 × 512 viewBoxes and the 16-unit
margin around the tile.

The splash and workspace header paint this bundled SVG directly using the
Compose Desktop SVG painter, which renders at the current pixel size. The
layout stays at 80 dp for the splash artwork and 40 dp for the workspace
logo. Native window and launcher icons still use the generated outputs below.

## Build-generated icon assets

```bash
./gradlew generateBranding
./gradlew verifyGeneratedBranding
```

All application icons are automatically generated from these SVGs during the normal
Gradle resource-processing, packaging and verification tasks. No manual
Inkscape, Python, Pillow or other native imaging tools are required. The
build-only Apache Batik renderer generates PNGs on the JVM. PNGs are then packed
into standard Windows ICO and macOS ICNS containers.

Files are written below `build/generated/danny-branding/` at the repository root:

| Generated path | Consumers |
| --- | --- |
| `ui/icons/danny.png` | `AppIdentity`, Linux launcher and AppImage |
| `compose/drawable/danny.png` | Compose native window icons |
| `packaging/danny.ico` | Windows EXE/MSI icon, 16, 24, 32, 48, 64, 128, 256 px |
| `packaging/danny.icns` | macOS bundle and Dock icon, 16 to 1024 px |

Both PNGs are byte-identical 1024 × 1024 exports. The Gradle task declares
tracked SVG inputs and output directories for incremental builds and caching.
The root `check` task validates image signatures, dimensions and consistency,
while the desktop packaging verification checks native icon signatures.

Compose reads native icon locations while configuring its `run` task. Those
paths use Gradle's `locationOnly` provider; the native `createDistributable`
task explicitly depends on `generateBranding` before consuming icon content.
The package CI job also configures `:desktop:run --dry-run` to catch startup
task configuration failures without launching a graphical application.

The README links the shared rendered website preview to the project site. The three canonical SVG sources
are tracked in Git. Native installers are built on their respective CI
operating systems. No trademark clearance is implied.
