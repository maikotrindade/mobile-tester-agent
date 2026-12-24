# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

A developer or QA engineer working locally, at a desk, with a device or emulator beside the browser. They write a scenario, run it, watch the device, then read the evidence. Often the same person runs the backend. (Confirmed.)

## Product Purpose

Turns plain-language test scenarios into real UI runs on Android, iOS and React Native apps. Success is a scenario written in a minute, run without touching test code, and a failure traced to the exact step that caused it.

## Positioning

Steps are sentences, not selectors. An LLM agent reads each one, drives a real device, and records every tool call, screenshot and result behind the verdict.

## Operating Context

- The dashboard runs on `localhost:5173` and proxies to a Ktor backend on `localhost:8080`.
- One run at a time, and it can be stopped. The dashboard waits three minutes for an answer; the agent itself has no time limit.
- Scenarios persist in Firestore and save automatically. Settings persist in the browser and are pushed to the backend.

## Capabilities and Constraints

- Four routes: scenarios (`/`), latest report (`/reports`), settings (`/settings`), system overview (`/about`).
- Only the latest report exists; there is no run history, and the interface must not imply one.
- During a run the report fills with tool calls as they happen (when logs are enabled), but tool calls are not mapped to scenario steps. Never imply which step is executing.
- The agent's closing summary carries the per-step verdict (`Step 1: PASS — reason`). Report status `completed` means the agent finished, not that the test passed.
- A run needs a goal, at least one step, and an app identifier from Settings.
- Tool results start with a status prefix: `OK`, `TAPPED`, `VISIBLE`, `NOT_VISIBLE`, `NOT_FOUND`, `AMBIGUOUS`, `ERROR`, `TIMEOUT`.
- English and French are both complete. No string is hardcoded in one language.

## Brand Commitments

- Name: Mobile Tester. Robot mark at `web/public/robot.png`.

## Product Principles

1. The scenario is the document. Everything else on the page serves writing or running it.
2. Evidence before verdict: a pass or fail is always one step from what proves it.
3. Say what is missing and where to fix it, before the run rather than after.
4. Never lose or destroy work silently.

## Accessibility & Inclusion

WCAG 2.2 AA is the floor for every route, in light and dark, in both languages: keyboard-complete, screen-reader announced, usable at 320px wide and 200% zoom, and respectful of reduced-motion and forced-colors settings. Status never relies on color alone.
