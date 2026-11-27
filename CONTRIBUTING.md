# Contributing

How changes reach `master`: branches, commits, pull requests and the order
of dependent work. The conventions follow
[Conventional Commits](https://www.conventionalcommits.org/) and
[Conventional Branch](https://conventional-branch.github.io/), with the
issue number taking the place of a ticket key.

## Branches

```
<type>/<issue>-<description>
```

| Part | Rule | Example |
|---|---|---|
| `type` | the [commit type](#commits) of the main change | `feat`, `fix`, `docs`, `refactor`, `perf`, `test`, `build`, `ci`, `chore` |
| `issue` | the GitHub issue the branch works on; omitted only for changes without an issue | `17` |
| `description` | two to five words, lowercase, separated by `-` | `format-versioning` |

Examples: `feat/17-format-versioning`, `fix/16-dense-playback`,
`docs/17-diagnostics-spec`, `chore/update-gradle`.

- Every branch starts from `master`, or from the branch it depends on (see
  [Dependent work](#dependent-work)).
- One branch has one purpose. Work that can be reviewed on its own gets its
  own branch.
- Branches are short-lived and deleted after they are merged.

The issue number links the branch to its issue the way a ticket key does in
Jira or GitLab, without a ticket system of its own. A large issue is split
into phases in its specification (for example
[diagnostics](docs/diagnostics.md#order)); each phase is one branch.

## Commits

```
<type>(<scope>): <summary>

<body: what and why, wrapped at 72 characters>

Refs #<issue>
```

- `type`: `feat` (new behavior), `fix` (wrong behavior corrected), `docs`,
  `refactor` (no behavior change), `perf`, `test`, `build`, `ci`, `chore`.
- `scope` (optional): the module or area, for example `format`, `core`,
  `adapter`, `runtime`, `diagnostics`.
- `summary`: imperative, lowercase, no period, at most 72 characters.
- A breaking change of the API or the replay format adds `!` after the type
  and a `BREAKING CHANGE:` footer that says what consumers must do.
- `Refs #<issue>` in the footer links the commit; `Closes #<issue>` belongs
  in the pull request, not in commits.
- Each commit builds and passes the tests, so history can be bisected.

## Pull requests

- Title in the commit format: `feat(format): version the replay format`.
  Pull requests are squash merged, and the title becomes the commit on
  `master`.
- The description says what changes and why, how it was verified, and
  links the issue (`Refs #17`, or `Closes #17` for the last part of it).
- Documentation in `docs/` changes in the same pull request as the behavior
  it describes.

## Dependent work

When a branch needs another one that is not merged yet, it is stacked on
it: it starts from that branch, and its pull request targets that branch.

1. Pull requests land from the bottom of the stack up.
2. After the base is squash merged, the next branch is moved onto `master`:

   ```
   git fetch origin
   git rebase --onto origin/master <old-base-branch> <branch>
   git push --force-with-lease
   ```

   and its pull request is retargeted to `master`.

Stacks are kept short. A phase that does not need the code of another one
starts from `master` even if it comes later in the plan.

## Build and checks

```
./gradlew build
```

builds every module and runs all tests. A pull request is ready when this
passes and the documentation is updated.
