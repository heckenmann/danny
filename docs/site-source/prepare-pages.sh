#!/usr/bin/env bash
# Prepare the static Danny landing page and validate its packaged artwork.
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."

site_url='https://danny.heckenmann.de/'
base_url="${1:-$site_url}"
if [[ "$base_url" == http://* ]]; then
    base_url="https://${base_url#http://}"
fi
base_url="${base_url%/}/"
if [[ ! "$base_url" =~ ^https://[a-zA-Z0-9.-]+(/[a-zA-Z0-9._~-]+)*/$ ]]; then
    echo "Expected an absolute HTTPS Pages base URL, got: $base_url" >&2
    exit 1
fi

destination=build/pages/danny
if [[ -e "$destination" ]]; then
    rm -r -- "$destination"
fi
mkdir -p "$destination"
cp -R docs/site/. "$destination/"
cp branding/danny.svg branding/danny-wordmark.svg "$destination/assets/"
sed -i "s|\.\./\.\./branding/|assets/|g; s|${site_url//./\\.}|$base_url|g" "$destination"/*.html
node docs/site-source/render-operator.mjs "$destination"
node docs/site-source/render-releases.mjs "$destination" "${RELEASE_METADATA_FILE:-}"

for image in "$destination"/assets/*.webp; do
    if [[ "$(head -c 4 "$image")" != RIFF || "$(dd if="$image" bs=1 skip=8 count=4 status=none)" != WEBP ]]; then
        echo "Expected materialized WebP image: $image" >&2
        exit 1
    fi
done
if [[ "$(od -An -tx1 -N3 "$destination/assets/social-preview.jpg" | tr -d ' \n')" != ffd8ff ]]; then
    echo "Expected a materialized JPEG social preview" >&2
    exit 1
fi

cat > "$destination/sitemap.xml" <<SITEMAP
<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
  <url>
    <loc>$base_url</loc>
  </url>
</urlset>
SITEMAP

cat > "$destination/robots.txt" <<ROBOTS
User-agent: *
Allow: /
Sitemap: ${base_url}sitemap.xml
ROBOTS

echo "Prepared Pages artifact at $destination for $base_url"
