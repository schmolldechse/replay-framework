# Contributing

How changes reach `master`: branches, commits, pull requests, epics and the
order of dependent work. The conventions follow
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

- Every branch starts from `master`, from its [epic](#epics), or from the
  branch it depends on (see [Dependent work](#dependent-work)).
- One branch has one purpose. Work that can be reviewed on its own gets its
  own branch.
- Branches are short-lived and deleted after they are merged.

The issue number links the branch to its issue the way a ticket key does in
Jira or GitLab, without a ticket system of its own. A large issue is an
[epic](#epics), split into phases in its specification; each phase is one
branch.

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
  their base: `master`, or the epic branch for a phase. Only an epic is
  merged with a merge commit (see [Epics](#epics)).
- The title is also the entry in the [changelog](#releases). What breaks goes
  into a `BREAKING CHANGE:` footer at the end of the description.
- The description says what changes and why, how it was verified, and
  links the issue (`Refs #17`, or `Closes #17` for the last part of it).
- Documentation in `docs/` changes in the same pull request as the behavior
  it describes.

## Epics

A feature too large for one pull request is an epic: one issue, a
specification that splits it into phases, and a long-lived integration
branch. `master` only receives the finished feature, never a half of it.

```
epic/<issue>-<description>          epic/17-diagnostics
```

```
master ─────────────────────────────────────────────●── merge commit
  └─ epic/17-diagnostics ──●──────●──────●───────────┘
       ├─ docs/17-diagnostics-spec ┘      │  (squash)
       ├─ feat/17-format-versioning ──────┘  (squash)
       └─ …one branch per phase
```

1. The epic branch starts from `master` and is pushed before the first
   phase. It holds no work of its own.
2. Each phase branch starts from the epic branch (or is stacked on the
   phase it needs), and its pull request targets the epic branch. Phases
   are squash merged into it, one commit per phase.
3. The epic takes changes from `master` by merging `master` into it
   (`git merge origin/master`), never by rebasing: open phase branches are
   built on its commits.
4. When every phase is merged and the acceptance criteria of the
   specification hold, one pull request merges the epic into `master` with
   a merge commit. `git log --first-parent master` then shows the epic as
   one entry, and its phases stay visible underneath. Its description
   closes the issue (`Closes #17`).

## Dependent work

When a branch needs another one that is not merged yet, it is stacked on
it: it starts from that branch, and its pull request targets that branch.

1. Pull requests land from the bottom of the stack up.
2. After the base is squash merged, the next branch is moved onto the
   branch the base was merged into (`master`, or the epic branch):

   ```
   git fetch origin
   git rebase --onto origin/<target> <old-base-branch> <branch>
   git push --force-with-lease
   ```

   and its pull request is retargeted to that branch.

Stacks are kept short. A phase that does not need the code of another one
starts from the epic branch even if it comes later in the plan.

## Build and checks

```
./gradlew build
```

builds every module and runs all tests, on every machine the same ones. A pull
request is ready when this passes and the documentation is updated.

- The build and its tests start the servers they talk to: PostgreSQL, S3 and
  SFTP. They need no Docker and no settings. PostgreSQL refuses to run as root.
- The adapters are tested against their own Paper version, and Replay Studio
  against each supported one (`test` and `test26_3`).
- A skipped test fails the build. A test that cannot run on some machine needs
  another design, not an assumption.
- After the first release a [golden replay](docs/format-versioning.md#compatibility-corpus)
  is never changed or removed. A test that fails on one asks for a new version.

The viewer is built with Bun, in `replay-viewer`:

```
bun install --frozen-lockfile
bun run check
bun test
bun run lint
bun run build
```

`.github/workflows/build.yml` runs both on Linux for every pull request, as the
jobs `gradle` and `viewer`, and builds what a [release](#releases) consists of;
`master` takes only what passed them.

The Gradle version is defined by `gradle/wrapper/gradle-wrapper.properties`.
Update it with `./gradlew wrapper --gradle-version <version>` and commit the
wrapper files together.

## Releases

Everything in the repository has one version, in `gradle.properties`, and nobody
changes it by hand. [Release Please](https://github.com/googleapis/release-please)
reads the commits on `master` and keeps a pull request open with the next version
and its changelog: `fix` raises the patch, `feat` the minor and `!` the major
version. Other types make no release.

1. Approve the workflows of the release pull request; GitHub does not run them by
   itself there. To test the release, build its branch with `./gradlew release`:
   the plugins, the agent and the pack are byte for byte those that will be published.
2. Merge it. The workflow `Release` tags the commit, fills the release and makes it
   public at the end. When it fails, run the failed job again.
3. Merge the pull request that follows. It sets the next `-SNAPSHOT` version, so that
   no later build passes for the release.

## License

Replay Framework is licensed under the Apache License 2.0 (see `LICENSE`).
By submitting a contribution you agree that it is licensed under the same
terms (inbound = outbound); no separate contributor agreement is required.
