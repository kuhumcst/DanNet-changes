# Pull requests and merging

The [README](README.md) explains how a change gets into DanNet. This page
has the rules for pull requests and for merging them.

## Pull requests

- A pull request adds one new
  [change file](https://github.com/kuhumcst/DanNet/blob/master/doc/change-files.md)
  to [`changes/`](changes) and nothing more. GitHub's
  [upload page](https://github.com/kuhumcst/DanNet-changes/upload/main/changes)
  for that folder opens a pull request from a saved file.
- The file name starts with the date and time, e.g.
  `2026-11-27T1406-stray-spaces.edn`. DanNet applies changes in the order of
  the file names so a new file has to sort after the merged ones. Rename the
  file with the current time if it doesn't.
- A check runs on every pull request. The check fails if a change no longer
  fits the data (e.g. the change removes a value that an earlier change
  already removed) or if the result breaks one of DanNet's editorial rules.
  A rule that only gives a warning doesn't fail the check.
- The check doesn't comment on the pull request so open the check itself to
  see the result.

## Merging

Anyone can open a pull request here but only people with write access to
this repository can merge one.

- GitHub lets you merge a pull request even if its check failed so look at
  the check first.
- Click "Update branch" if someone merged another pull request after the
  check ran and then wait for the new check. The old check ran without the
  other change and the DanNet server can't load a `merged.edn` in which two
  changes clash (e.g. both remove the same value).
- After a merge a [job](.github/workflows/merge.yml) commits the permanent
  IDs and the new [`merged.edn`](merged.edn) to `main`. The change shows in
  the editor on wordnet.dk a few minutes later.
