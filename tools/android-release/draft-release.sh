#!/usr/bin/env bash
# Requires the exact authorized release branch and the stable CI identity. Runs only in GitHub.
set -euo pipefail
umask 077
: "${GITHUB_REPOSITORY:?}" "${RELEASE_REF:?}" "${RELEASE_SHA:?}" "${RUNNER_TEMP:?}" "${VERSION:?}" "${PREVIOUS:?}" "${PREVIOUS_SHA:?}" "${GH_TOKEN:?}"
[[ "$GITHUB_REPOSITORY" == SuvenSeo/spotless &&
   "$RELEASE_REF" == "refs/heads/release/spotless-$VERSION" &&
   "$RELEASE_SHA" =~ ^[a-f0-9]{40}$ &&
   "$VERSION" =~ ^[0-9]+\.[0-9]\.[0-9]{1,2}$ &&
   "$(git rev-parse HEAD)" == "$GITHUB_SHA" ]]
tag="v$VERSION"
repo="$GITHUB_REPOSITORY"
asset="Spotless-$VERSION-Verification.json"
work="$(mktemp -d "$RUNNER_TEMP/spotless-draft.XXXXXXXX")"

still_current() {
  local current existing previous_commit
  current="$(git ls-remote origin "$RELEASE_REF" | cut -f1)"
  existing="$(git ls-remote origin "refs/tags/$tag")"
  previous_commit="$(git ls-remote origin "refs/tags/$PREVIOUS" "refs/tags/$PREVIOUS^{}" | tail -n1 | cut -f1)"
  [[ "$current" == "$RELEASE_SHA" && -z "$existing" && "$previous_commit" == "$PREVIOUS_SHA" ]]
  [[ "$(gh api "repos/$repo/releases/latest" --jq .tag_name)" == "$PREVIOUS" ]]
}

list_target_releases() {
  # Require a successful listing, even when no candidate exists. A transient API error,
  # malformed response or other target is not authorization to create a replacement.
  gh api --paginate --slurp "repos/$repo/releases?per_page=100" |
    jq -e --arg tag "$tag" '
      if type == "array" and all(.[]; type == "array") then (add // [])
      else error("Invalid paginated release listing") end |
      if all(.[]; type == "object" and (.tag_name | type == "string")) then .
      else error("Invalid release in listing") end |
      map(select(.tag_name == $tag))
    ' > "$work/tag-releases.json"
}

select_target_draft() {
  jq -e --arg sha "$RELEASE_SHA" '
    if length != 1 then error("Expected exactly one matching draft record") else .[0] end |
    if .target_commitish == $sha and .draft == true and .prerelease == false then .
    else error("Existing record is not an exact, unpublished stable draft") end
  ' "$work/tag-releases.json" > "$work/draft.json"
}

target_draft() {
  list_target_releases
  select_target_draft
}

case "${1:-}" in
  stage)
    : "${2:?Provide the sealed candidate directory}"
    [[ ( "$GITHUB_EVENT_NAME" == workflow_dispatch || "$GITHUB_EVENT_NAME" == push ) &&
       "$GITHUB_REF" == "$RELEASE_REF" && "$GITHUB_SHA" == "$RELEASE_SHA" && -s "$2/$asset" ]]
    sha="$(sha256sum "$2/$asset" | cut -d' ' -f1)"
    still_current
    python3 -B tools/release_history.py CHANGELOG.md "$VERSION" > "$work/notes.md"
    [[ -s "$work/notes.md" ]] && grep -qF '<!-- spotless-release-history-v1' "$work/notes.md"
    # Retrying never overwrites a draft: content that differs must be reviewed and cleared explicitly.
    list_target_releases
    if [[ "$(jq -er 'length' "$work/tag-releases.json")" == 0 ]]; then
      still_current
      gh release create "$tag" --repo "$repo" --target "$RELEASE_SHA" --draft \
        --title "Spotless $VERSION" --notes-file "$work/notes.md"
      list_target_releases
    fi
    select_target_draft
    id="$(jq -er '.id' "$work/draft.json")"
    expected=( "$2"/* )
    if [[ "$(jq -er '.assets|length' "$work/draft.json")" == 0 ]]; then
      gh release upload "$tag" --repo "$repo" "${expected[@]}"
    fi
    gh api "repos/$repo/releases/$id" > "$work/staged.json"
    python3 -B tools/android_release_quality.py staged "$VERSION" \
      --manifest "$2/$asset" --release "$work/staged.json"
    jq -j '.body' "$work/staged.json" > "$work/notes-server.md"
    python3 - "$work/notes.md" "$work/notes-server.md" <<'PY'
import sys
from pathlib import Path
a, b = (Path(p).read_text().strip() for p in sys.argv[1:])
if a != b:
    raise SystemExit("Draft release notes differ")
PY
    still_current
    {
      echo '### Verified draft (not public)'
      echo
      echo "Revision: $RELEASE_SHA"
      echo "Verification.json SHA-256: $sha"
      echo 'Real-device and native-language evidence for these exact APK bytes must be reviewed before publication.'
    } >> "$GITHUB_STEP_SUMMARY"
    ;;
  publish)
    if [[ "$GITHUB_EVENT_NAME" == push ]]; then
      [[ "$GITHUB_REF" == "refs/heads/approve/spotless-$VERSION" &&
         "${2:-}" == "tools/android-release/$VERSION-publish.json" && -s "$2" ]]
      APPROVED_MANIFEST_SHA256="$(jq -er '.verification_sha256' "$2")"
      SIGNED_DEVICE_REVIEW="$(jq -ce '.device_review' "$2")"
    else
      [[ "$GITHUB_EVENT_NAME" == workflow_dispatch && "$GITHUB_REF" == "$RELEASE_REF" ]]
    fi
    [[ "${APPROVED_MANIFEST_SHA256:-}" =~ ^[a-f0-9]{64}$ && -n "${SIGNED_DEVICE_REVIEW:-}" ]]
    still_current
    target_draft
    printf '%s\n' "$SIGNED_DEVICE_REVIEW" > "$work/device-review.json"
    gh release download "$tag" --repo "$repo" --pattern "$asset" --dir "$work"
    id="$(python3 -B tools/android_release_quality.py staged "$VERSION" \
      --manifest "$work/$asset" --release "$work/draft.json" --approved-digest "$APPROVED_MANIFEST_SHA256" \
      --signoff "$work/device-review.json")"
    python3 -B tools/release_history.py CHANGELOG.md "$VERSION" > "$work/notes.md"
    jq -j '.body' "$work/draft.json" > "$work/notes-server.md"
    python3 - "$work/notes.md" "$work/notes-server.md" <<'PY'
import sys
from pathlib import Path
a, b = (Path(p).read_text().strip() for p in sys.argv[1:])
if a != b:
    raise SystemExit("Release notes no longer match authored source")
PY
    # Recheck publication guards after verification and immediately before the only public write.
    still_current
    gh api "repos/$repo/releases/$id" > "$work/pre-publish.json"
    cmp -s <(jq -S . "$work/draft.json") <(jq -S . "$work/pre-publish.json")
    gh api --method PATCH "repos/$repo/releases/$id" -F draft=false -f make_latest=true >/dev/null
    for attempt in {1..8}; do
      if gh api "repos/$repo/releases/latest" > "$work/public.json" &&
         jq -e --argjson id "$id" --arg tag "$tag" --arg sha "$RELEASE_SHA" \
           '.id==$id and .tag_name==$tag and .target_commitish==$sha and (.draft|not) and (.prerelease|not)' \
           "$work/public.json" >/dev/null &&
         diff -u <(jq -S '[.assets[] | {name,state,digest,size}] | sort_by(.name)' "$work/draft.json") \
                 <(jq -S '[.assets[] | {name,state,digest,size}] | sort_by(.name)' "$work/public.json") &&
         [[ "$(git ls-remote origin "refs/tags/$tag" "refs/tags/$tag^{}" | tail -n1 | cut -f1)" == "$RELEASE_SHA" ]]; then
        printf 'Verified public stable release: https://github.com/%s/releases/tag/%s\n' "$repo" "$tag"
        exit 0
      fi
      sleep 5
    done
    echo 'GitHub did not confirm the exact public release; do not report it as live' >&2
    exit 1
    ;;
  *) echo 'Usage: draft-release.sh stage <sealed-directory> | publish' >&2; exit 2 ;;
esac
