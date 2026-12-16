#!/usr/bin/env bash
# Read-only metadata check for issue #16. Does not download or run a server.
set -euo pipefail
mc=${1:-26.4}
[[ $mc =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || { echo "Expected a Minecraft version" >&2; exit 2; }
ua='ODailyQuests/3.0.16 (https://github.com/wickidcow/ODailyQuests)'
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

fetch() {
  curl -sS --max-time 30 --retry 2 -A "$ua" -o "$tmp/$1" -w '%{http_code}' "$2"
}

status=0
for vendor in Folia Leaf; do
  if [[ $vendor == Folia ]]; then
    base=https://fill.papermc.io/v3/projects/folia
    url="$base/versions/$mc/builds"
    catalog="$base"
    absent='.project.id == "folia" and ([.versions[][]] | length > 0 and index($mc) == null)'
  else
    base=https://api.github.com/repos/Winds-Studio/Leaf/releases
    url="$base/tags/ver-$mc"
    catalog="$base?per_page=100"
    absent='type == "array" and length > 0 and all(.[]; .tag_name != ("ver-" + $mc))'
  fi
  printf '%s %s %s\n' "$vendor" "$mc" "$url"
  if ! code=$(fetch build "$url"); then
    code=transport-error
  fi
  if [[ $code == 404 ]] && [[ $(fetch catalog "$catalog") == 200 ]] &&
      jq -e --arg mc "$mc" "$absent" "$tmp/catalog" >/dev/null; then
    echo "UNAVAILABLE (HTTP 404 and absent from vendor listing)"
    if [[ $status == 0 ]]; then status=1; fi
    continue
  fi
  if [[ $code == 200 ]]; then
    if [[ $vendor == Folia ]]; then
      select_asset='(first(.[] | select(.channel == "STABLE")) //
        first(.[] | select(.channel == "BETA" or .channel == "ALPHA"))) as $b |
        $b.downloads["server:default"] | .checksums.sha256 as $sha |
        select(.name == ("folia-" + $mc + "-" + ($b.id|tostring) + ".jar") and
          .url == ("https://fill-data.papermc.io/v1/objects/" + $sha + "/" + .name)) |
        [.name, $sha, $b.channel]'
    else
      select_asset='select(.tag_name == ("ver-" + $mc) and .draft == false) |
        [.assets[] | select(.state == "uploaded" and
          (.name | startswith("leaf-" + $mc + "-")) and
          (.name | test("-[0-9]+[.]jar$")) and
          .browser_download_url == ("https://github.com/Winds-Studio/Leaf/releases/download/ver-" + $mc + "/" + .name) and
          (.digest | startswith("sha256:")))] |
        select(length == 1) | .[0] | [.name, .digest[7:]]'
    fi
    if asset=$(jq -er --arg mc "$mc" "$select_asset"' | select(.[1] | test("^[a-f0-9]{64}$")) | @tsv' "$tmp/build"); then
      echo "LISTED (metadata only) $asset"
      continue
    fi
  fi
  echo "INCONCLUSIVE (HTTP $code or unexpected metadata)" >&2
  status=2
done
exit "$status"
