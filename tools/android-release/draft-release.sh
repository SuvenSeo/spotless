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

wait_for_previous_private_snapshot() {
  # This v16-only handoff is read-only. An independently verified/authorized job
  # may relabel exactly the older, unpublished snapshot. This runner never edits it.
  local old_sha=d12215ad8c9ce336f8c3845bd085fc7fff274448 old_id=486363000
  local older_tag archive_tag=spotless-private-archived-16.0.0-d12215a
  local old_manifest=sha256:ef10b8b0a0ecce9ff3c7287b2ef171dc1deef716763d72254b18b1071f2fd7d3
  [[ "$VERSION" == 16.0.0 && "$RELEASE_SHA" != "$old_sha" ]] || return 0
  if ! jq -e --argjson id "$old_id" --arg old "$old_sha" --arg manifest "$old_manifest" --arg asset "$asset" '
      length == 1 and .[0].id == $id and .[0].target_commitish == $old and
      .[0].draft == true and .[0].prerelease == false and .[0].name == "Spotless 16.0.0" and
      (.[0].assets | length == 15 and all(.[]; .state == "uploaded") and
          any(.[]; .name == $asset and .digest == $manifest))
    ' "$work/tag-releases.json" >/dev/null; then
    return 0  # Non-matching records still meet the original refusal path below.
  fi
  jq -S '.[0] | {id, draft, prerelease, target_commitish, body, assets: [.assets[] |
       {id,name,size,digest,state}] | sort_by(.name)}' "$work/tag-releases.json" > "$work/older-content.json"
  echo 'Exact replacement verified and sealed; waiting for authorized archival of the older private draft.'
  for attempt in {1..54}; do
    still_current
    gh api "repos/$repo/releases/$old_id" > "$work/older-current.json"
    jq -S '{id, draft, prerelease, target_commitish, body, assets: [.assets[] |
         {id,name,size,digest,state}] | sort_by(.name)}' "$work/older-current.json" > "$work/older-current-content.json"
    cmp -s "$work/older-content.json" "$work/older-current-content.json" ||
      { echo 'Older private draft contents or publication status changed unexpectedly' >&2; return 1; }
    older_tag="$(jq -er '.tag_name' "$work/older-current.json")"
    if [[ "$older_tag" == "$archive_tag" ]]; then
      list_target_releases
      if [[ "$(jq -er 'length' "$work/tag-releases.json")" == 0 ]]; then
        echo 'Archived prior draft still private; all previous notes and asset records preserved.'
        return 0
      fi
    elif [[ "$older_tag" != "$tag" ]]; then
      echo 'Older private draft has unexpected tag metadata' >&2
      return 1
    fi
    sleep 10
  done
  echo 'Older private draft has not been safely archived; do not replace or publish it' >&2
  return 1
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
    wait_for_previous_private_snapshot
    if [[ "$(jq -er 'length' "$work/tag-releases.json")" == 0 ]]; then
      still_current
      gh release create "$tag" --repo "$repo" --target "$RELEASE_SHA" --draft \
        --title "Spotless $VERSION" --notes-file "$work/notes.md"
      # GitHub's authenticated release list can briefly trail its create response.
      # Re-read only; never create a second record or write through an API failure.
      for attempt in {1..8}; do
        list_target_releases
        [[ "$(jq -er 'length' "$work/tag-releases.json")" == 0 ]] || break
        sleep 3
      done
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
