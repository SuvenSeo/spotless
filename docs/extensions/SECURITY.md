# Extensions: trust, gates and disclosure

The store shows where a package came from and how much that listing vouches for it. The label is
a signal for the install prompt, never a permission: every tier gets the same prompt, the same
list of actions with their reasons, and the same "install at your own risk" tick.

## Trust tiers

| Tier | Where it comes from | What it means |
|---|---|---|
| **Verified** | the id is named in the `verified` list of the owner-published index (`Catalog.OFFICIAL`) | the owner reviewed this extension (one pull request each) and the listing carries its package hash |
| **Community** | listed in the owner's index without its own line, or found by the GitHub topic search | a real author's release, read by the app, checked by nobody in the project |
| **Unreviewed** | any other repository the user added, or a package installed from a file | the index is not the owner's, so nothing in it can vouch for the package |

The index is a plain JSON file; the tier comes only from *which* index was read and whether it
names the id. A repository the user adds cannot claim `verified` for itself: `TrustTiers.of` treats
every non-owner index as unreviewed, whatever it writes in its own file. Making the owner's list
verifiable cryptographically (a signed index) is not done yet; today it is owner-published over
HTTPS from a repository the project controls, which is the same guarantee as the app's other
downloads.

Rules the app keeps for every tier, without exception:

- The install prompt lists every action, its level and the author's reason. There is no way for an
  extension to hide an action or turn one on later without a new prompt.
- `network` is limited to the hosts the manifest lists; anything else needs `network.any`, which is
  critical and asks separately.
- A protected surface (the install prompt, the app's own chrome) is never drawn over by an extension.
- The extension runs in a sandbox with no Android API, no filesystem, and no access to the app's
  Spotify tokens (see `API.md` §4–6).

Changing this model is out of scope for a store feature: if an extension needs something the
sandbox does not offer, that is an app change with its own review, not something a trust tier grants.

## Automated gates

`myspoti-ext gate` is the check a repository can run in CI before listing a package:

```
myspoti-ext gate <folder|zip> [--index index.json]
```

It builds the package in memory (or reads the zip), then prints one pass/fail report and exits 1
on any failure:

- **Manifest** — every problem `Manifest.problems()` and `settingFieldProblems()` find (id shape,
  version, API version, description length, missing `why`, action/setting consistency).
- **Permissions** — the actions asked, sorted so critical ones read first, each with its level,
  its hosts and the author's reason; the hosts reachable; a package that asks for nothing fails.
- **Package hash** — the sha256 of the exact bytes that would be published.
- **Index** — with `--index`, the entry must exist, carry a `sha256`, and match this package's; the
  report names the trust tier it would be shown with and, for a community entry, that its id has
  to be added to the index's `verified` list once reviewed.

`myspoti-ext check` remains the developer-facing view of the same rules (plus script load and hook
listing); `gate` is its CI-shaped subset with a stable exit code.

## Index format, trust addition

`index.json` gains one optional field (format 1 is unchanged, older apps ignore it):

```json
{
  "format": 1,
  "name": "Myspoti extensions",
  "verified": ["io.github.someone.lyrics", "io.github.another.radio"],
  "extensions": [ ... ]
}
```

- `verified` lists the ids the owner vouches for. An entry it does not name is shown as community.
- The field is additive: an index without it still installs, and every entry shows as community.
- The list is per id, not per version: a new version of a verified extension keeps the tier, and
  its hash is checked the same way as before (`sha256` in the entry).

## Security disclosure

If you find a problem in an extension, in the extension sandbox, or in this trust model:

- **In an extension listed in the index** — open an issue or a security advisory on that
  extension's repository; the owner can also remove it from the index and publish it under
  `blocked` (the app turns a blocked package off, whatever tier it has).
- **In the sandbox, the host, or the app** — report it privately to the project
  (github.com/SuvenSeo/spotless → *Security* → *Report a vulnerability*; upstream origin:
  github.com/kota-zo/myspoti). Do not open a public issue
  for anything that lets an extension reach the filesystem, another app's data, the Spotify tokens,
  or draw over a protected surface.
- **In an index** — a listed `sha256` that does not match the package is a defect the store blocks;
  report it so the entry can be fixed rather than worked around.

Please include: the extension id and version (or the index address), what it could reach that it
should not, and the smallest script that shows it. The project answers within a few days; a
confirmed sandbox escape gets the affected extension blocked from the owner's index in the same
release the fix ships in.
