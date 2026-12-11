# Working on this repository as an agent

Several AI agents and one person work here from a shared queue of GitHub issues. Read this file before anything else. For how the code is laid out and how to build it, see [docs/development.md](docs/development.md).

## Taking work

1. The person tells you what to pull: "the next ready issue", "the next `area:songs` issue", or a number.
2. A **ready** issue is open and has neither the `in-progress` nor the `blocked` label. Take `priority:1` before `priority:2` before `priority:3`, lowest number first.
3. **Collision rule.** Issues carry `touches:` labels for the large shared files. Do not take an issue if any open `in-progress` issue has one of the same `touches:` labels. `touches:strings` is the exception: it only warns of small conflicts in `strings.xml`.
4. **Claim before you write code.** Add the `in-progress` label and comment with the name of your branch. If the label is already there when you look again, someone got there first: pick another.
5. One issue per branch, and one pull request per issue.
6. If you find more work than the issue covers, open a new issue for it with the same four sections and labels. Do not widen the one you hold.
7. If you stop without finishing, say so in a comment and remove `in-progress`.

## Before opening a pull request

Run all three, and say in the pull request that you did:

```sh
gradle :app:testDebugUnitTest
gradle :app:lintDebug
gradle :app:assembleDebug
```

- Never skip, disable or delete a test to get a pass. If a test is wrong, fix it and say why in the pull request.
- Do not change `versionCode` or `versionName` in `app/build.gradle`, or the first line of `docs/release-notes.md`, on a branch. See "Releases".
- Do not commit scratch files, build output, or any recording of a person's hands or practice history. The reduced recordings already under `app/src/test/resources` are the only ones that belong here.
- Keep personal details out of code, commits, issues and pull requests: this repository is public.

## The pull request

- Title says what changed. The body starts with `Closes #N`.
- State what was run and what was not. Nothing is "tested on the glasses" unless a person wore them and said so.
- For an issue labelled `needs-glasses`, include a section headed **On the glasses** listing what a person should look at on the device, as short steps. Put the `needs-glasses` label on the pull request too.

## Merging

- You merge your own pull request, and only your own. No approval from a person is needed.
- Merge when the checks on the pull request have passed and the branch is up to date with `main`. Until pull requests are checked automatically (issue #6), your local run of the three commands is the check.
- If `main` has moved, merge `main` into your branch and run the checks again. Never force-push over commits you did not write.
- After merging: make sure the issue is closed, remove `in-progress`, delete the branch, and remove `blocked` from any issue that was waiting on yours.

## Releases

A push to `main` builds the app. It publishes a release only when `versionName` names a version that has no release yet, and it fails if the first line of `docs/release-notes.md` is not `<!-- vX.Y.Z -->` for that version. So:

- A merge that leaves the version alone publishes nothing. That is the normal case.
- Cutting a release is a separate step, done on its own branch only when the person asks for one: raise `versionCode` and `versionName`, rewrite `docs/release-notes.md` for everything merged since the last release, and update the version marker quoted in the README.
- `versionCode` only ever goes up. Android will not install a lower one over a higher one.

Issue #7 is to replace this with a scheme where branches cannot conflict over release notes. When it lands, this section changes.

## Things learnt the hard way

- **The glasses add light.** Dark is transparent and soft gradients wash out. Text and controls in the spatial studio need solid, bright edges.
- **The renderer on the glasses is fragile.** Loading models side by side, re-parenting entities made by Compose for XR, and disabling a window under a Compose panel have each closed the app with a native abort. Load models one after another, and treat a change of that kind as `needs-glasses`.
- **Every glTF mesh primitive needs an index list**, or it silently does not appear. `StrikeModelsTest` checks this.
- **The device moves its coordinate spaces.** What is at the piano is kept in the space the keys were measured in and transformed when drawn.
- [docs/polish-notes.md](docs/polish-notes.md) records what was tried, by version, and what was declined and why. Read the relevant part before redoing something.
