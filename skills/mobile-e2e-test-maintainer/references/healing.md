# Healing recipes

| Found | Do | Do not |
|---|---|---|
| Label renamed on purpose | Use the new label in every step and in `expect` | Shorten it to a fragment that matches both |
| Control moved | Say where it is now; add the navigation or scroll step | Fall back to coordinates |
| New step in the flow (dialog, consent) | Add a step that handles it and checks it closed | Write "if a dialog appears, dismiss it" when it always appears |
| Slow load | `Wait 3 seconds, then verify …`, sized from the code or the evidence | Add waits everywhere |
| Wrong element tapped | Add the kind of control and its place: `the 'Search' tab in the bottom navigation bar` | Rely on "the second one" when a unique label exists |
| Short-lived snackbar missed | Check the lasting result (the new item is in the list) | Delete the check |
| Screen contains `Error` | Move that check to `expect`, which reads the screen without the agent | Drop the check |
| Label with `&` or quotes | Match a fragment without them that is still unique | Match a single common word |
| Leftover state | Make the steps work from any state, or run with `--clear-data` | Depend on another scenario running first |
| Changing data | Assert on structure or on data the test created | Assert on today's value |
| Too long, loses its place | Split into two independent scenarios that together keep every check | Cut the checks |
| Element has no label | Report it; suggest a content description or `testID` | Accept coordinates as permanent |

## Is it still the same test?

A repair is valid only if every answer is yes:

1. Is `goal` unchanged, or changed only to follow a proven rename?
2. Does each old assertion have an equal or stronger one now?
3. Would `expect` be false if the feature were broken?
4. Does every edit trace back to the cause you named?

## Example

Commit `a1b2c3 feat: rename Create Post to Publish` broke this:

```diff
   "goal": "A new post appears in the feed",
   "steps": [
     "Tap the 'Add' tab in the bottom navigation bar and verify the 'Description' field is visible",
     "Type 'Hello from E2E' into the 'Description' field",
-    "Tap the 'Create Post' button and verify 'Hello from E2E' is visible in the feed"
+    "Tap the 'Publish' button and verify 'Hello from E2E' is visible in the feed"
   ],
   "expect": ["Hello from E2E"]
```

One label changed, the outcome is still checked. Had the button worked but the post never appeared, the right result would be **no edit** and a bug report.
