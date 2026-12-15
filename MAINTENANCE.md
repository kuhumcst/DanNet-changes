# Technical maintenance

This page is for the developers who maintain this repository. GitHub runs
two jobs here: [`check.yml`](.github/workflows/check.yml) checks each pull
request and [`merge.yml`](.github/workflows/merge.yml) updates
[`merged.edn`](merged.edn) after each merge.

## DanNet's code

Both jobs run code from
[DanNet's repository](https://github.com/kuhumcst/DanNet) at the commit that
[`deps.edn`](deps.edn) specifies.

Update `deps.edn` whenever DanNet's code for reading or writing change files
or `merged.edn` changes. Otherwise the DanNet server and the jobs run
different versions of that code and one of them may reject a file that the
other wrote (see
[When the format changes](https://github.com/kuhumcst/DanNet/blob/master/doc/change-files.md#when-the-format-changes)).

## Settings on GitHub

GitHub stores these settings outside the files of this repository so set
the settings again if you ever recreate the repository.

- GitHub blocks the `pull_request_target` event in public repositories by
  default and the check can't start without that event. The policy in
  [`.github/check-policy.json`](.github/check-policy.json) allows the event
  for `check.yml` only. This command creates the policy:

  ```bash
  gh api -X POST repos/kuhumcst/DanNet-changes/actions/policies \
    -H "X-GitHub-Api-Version: 2026-03-10" --input .github/check-policy.json
  ```

- "Always suggest updating pull request branches" (under General) adds the
  "Update branch" button that curators use before
  [merging](CONTRIBUTING.md#merging).
- "Automatically delete head branches" (also under General) deletes a pull
  request's branch after the merge.

## Testing the jobs

The script [`test/workflows.bb`](test/workflows.bb) runs both jobs on your
own computer without GitHub. Start DanNet locally first (see
[Development](https://github.com/kuhumcst/DanNet/blob/master/README.md#development)
in DanNet's README). Then run this in the folder of this repository:

```bash
bb test/workflows.bb
```

You need [Babashka](https://babashka.org), git and Clojure. The script tries
good and bad pull requests in a temporary copy of the repository while your
local DanNet does the checking.

Run the script before you change a workflow file or the commit in
`deps.edn`. The script can't test GitHub's side, e.g. whether a workflow
starts at all.

## Releases

Move the change files from [`changes/`](changes) to a new folder in
[`released/`](released) after each new release of DanNet. Name the folder
after the release, e.g. `released/2026-12-24/`. This is the last step of
DanNet's
[Database Release Workflow](https://github.com/kuhumcst/DanNet/blob/master/README.md#database-release-workflow).

Keep the old files because they show which IDs are in use. The merge job
also takes the name of the newest folder in `released/` as the release that
the current changes build on.
