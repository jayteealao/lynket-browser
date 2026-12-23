# Runbook: rebase-refused

## When this fires

GitHub refuses to rebase a pull request, with a message that matches one of these patterns:

- `can't be rebased`
- `cannot be rebased`

This happened with a pull request of 748 commits. `main` requires a linear history, so a merge commit
is not an option, and a squash would turn the pull request into one commit.

## Steps

1. Fetch, then check that `main` is an ancestor of the branch. Exit code 0 means yes:

   ```bash
   git fetch origin
   git merge-base --is-ancestor origin/main origin/<branch>
   ```

2. If it is not, rebase the branch onto `origin/main`, push it, and wait for the checks again.
3. Get the maintainer's explicit go. This step can't be undone: `main` refuses a force push.
4. Fast-forward `main` to the pushed branch. Never add `--force`:

   ```bash
   git push origin origin/<branch>:refs/heads/main
   ```

5. Check that GitHub shows the pull request as merged.

## Notes

The push needs the admin bypass of the `Protection` ruleset on `main`. The commits land with their
hashes unchanged.
