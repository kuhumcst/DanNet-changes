# Changes to DanNet

[DanNet](https://wordnet.dk) is the Danish wordnet. This repository is where
people propose corrections and additions to DanNet and where curators accept
them.

## How a change gets into DanNet

The editor on wordnet.dk is off by default. Tick the checkbox on the
[privacy page](https://wordnet.dk/dannet/page/privacy) to turn it on in your
browser. A change then goes through these steps:

1. The author edits entries in the editor and saves the edits as a
   [change file](https://github.com/kuhumcst/DanNet/blob/master/doc/change-files.md)
   in the EDN format.
2. The author
   [opens a pull request](https://github.com/kuhumcst/DanNet-changes/upload/main/changes)
   here with that file.
3. A [check](CONTRIBUTING.md#pull-requests) asks the API of the DanNet
   server at wordnet.dk whether the changes fit the current data and follow
   DanNet's editorial rules.
4. A curator reviews the pull request and accepts the change by
   [merging](CONTRIBUTING.md#merging) it.
5. The merge starts a job that gives each new entry a permanent ID and
   writes all accepted changes to [`merged.edn`](merged.edn).
6. The DanNet server loads `merged.edn` within a few minutes. From then on
   people who use the editor see the change while other visitors still see
   the latest release.
7. The change becomes part of DanNet itself whenever the
   [next release](MAINTENANCE.md#releases) comes out.

## The files

- The [`changes/`](changes) folder contains the change files accepted since
  the latest release.
- The [`released/`](released) folder contains the change files of earlier
  releases.
- The file [`merged.edn`](merged.edn) (generated after each merge) contains
  every change from `changes/`. Don't edit `merged.edn` by hand.

## Read more

- [CONTRIBUTING.md](CONTRIBUTING.md) has the rules for pull requests and
  for merging them.
- [MAINTENANCE.md](MAINTENANCE.md) is for the developers who maintain the
  jobs and the settings of this repository.
- [DanNet's repository](https://github.com/kuhumcst/DanNet) documents
  [the editor](https://github.com/kuhumcst/DanNet/blob/master/doc/editor.md)
  and
  [the format of a change file](https://github.com/kuhumcst/DanNet/blob/master/doc/change-files.md).
