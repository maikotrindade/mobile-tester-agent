# Frontend (web)

The dashboard is a single-page React app under [web/](../web/) that lets users author test scenarios, configure the LLM, and view the system overview. It is built with **Vite + React 19 + TypeScript**, stores user-authored scenarios in **Firebase Firestore**, and talks to the Ktor backend through a Vite dev proxy.

---

## 1. Stack at a glance

| Concern | Choice |
|---|---|
| Bundler / dev server | Vite 8 |
| UI library | React 19 + react-dom |
| Routing | react-router-dom 7 (`BrowserRouter`) |
| HTTP | axios 1.23 (for `/run-test`); native `fetch` (for `/models`, `/api-keys` and `/config`) |
| Persistence (scenarios) | Firebase 13 — Firestore |
| Fonts | Atkinson Hyperlegible Next + Mono, self-hosted through Fontsource |
| i18n | Custom lightweight context (English / French) |
| Styling | CSS Modules per component, shared controls in `ui.module.css`, tokens in `index.css`. See [DESIGN.md](../DESIGN.md) |
| Theming | `data-theme` attribute on `<html>`; follows the system until the user chooses |
| Accessibility | WCAG 2.2 AA; `axe-core` checks in `src/a11y.test.tsx` |
| Lint | eslint 10 + typescript-eslint + react-hooks/refresh plugins |

Configured in [web/package.json](../web/package.json), [web/vite.config.ts](../web/vite.config.ts), [web/tsconfig.json](../web/tsconfig.json), [web/eslint.config.js](../web/eslint.config.js).

---

## 2. Routes

Defined in [web/src/App.tsx](../web/src/App.tsx) using `react-router-dom`:

| Path | Component | Purpose |
|---|---|---|
| `/` | [Home](../web/src/pages/home/Home.tsx) | Author scenarios, list saved ones, run tests |
| `/explore` | [Explore](../web/src/pages/explore/Explore.tsx) | Let the agent look for problems without steps |
| `/reports` | [Reports](../web/src/pages/reports/Reports.tsx) | Latest run: result, cost, step verdicts, assertions, recording, event timeline, list of runs |
| `/reports/:runId` | [PastReport](../web/src/pages/reports/PastReport.tsx) | The same report for an earlier run, from [`GET /runs/{runId}`](api.md#get-runs) |
| `/settings` | [Settings](../web/src/pages/settings/Settings.tsx) | LLM / agent configuration |
| `/about` | [About](../web/src/pages/about/About.tsx) | System overview + architecture diagram |

The shell wraps every route in `<LanguageProvider>` → `<RunProvider>` → `<BrowserRouter>` → `<TopNav>` / `<main>` / `<Footer>`. It also provides the skip link, moves focus to the page heading on navigation, and announces run changes to screen readers.

```mermaid
graph LR
    App[App.tsx] --> LP[LanguageProvider]
    LP --> Run[RunProvider]
    Run --> Router[BrowserRouter]
    Router --> Nav[TopNav]
    Router --> Main[Routes]
    Router --> Footer[Footer]
    Main --> Home[Home /]
    Main --> Explore[Explore /explore]
    Main --> Reports[Reports /reports]
    Main --> Settings[Settings /settings]
    Main --> About[About /about]
```

---

## 3. Home page — scenario CRUD + run

[web/src/pages/home/Home.tsx](../web/src/pages/home/Home.tsx)

### Files

* `Home.tsx` — page state and validation
* `scenarios.ts` — every Firestore call
* `useDraft.ts` — the open scenario and its auto-save
* `ScenarioList.tsx`, `StepLine.tsx`, `RunBoard.tsx` — the index, the steps, and the run controls

### Auto-save

Edits save 600 ms after the last change, and at once when the user opens another scenario, runs the test or leaves the page. A new scenario gets its Firestore id before the first save, so quick edits cannot create it twice. It is first written as soon as it has a goal or a step, and a failed save offers a retry. The open scenario is kept in memory, so a trip to Settings does not close it.

### Running a test

[web/src/run/RunContext.tsx](../web/src/run/RunContext.tsx) owns the run, so it survives navigation. `start()` posts `{ goal, packageName, steps, persona, deviceSerial }` to `/api/run-test` with a 3-minute timeout. `packageName` comes from `localStorage` (set in Settings) and is **required**; without it the board links to Settings instead of calling the backend.

The response is the agent's closing summary. [verdicts.ts](../web/src/run/verdicts.ts) reads its `Step N: PASS|FAIL — reason` lines, and each verdict appears on its step. If a step has no verdict, the run is reported as finished without one and the raw summary is shown. Editing or moving a step retires its verdict. The link to the report uses the run id from the `X-Run-Id` header, or from the body of `/api/explore`.

### Stopping a test

While a run is active the Run button becomes **Stop test**, which calls `POST /api/stop-test`. The original `/run-test` request then returns `Test stopped by user`, which ends the run in the UI. If the report says a run is active that this page is not waiting for (after a reload or the 3-minute timeout), the board and the report offer their own Stop button. See [api.md](api.md#post-stop-test).

### Personas and exploration

[PersonaField.tsx](../web/src/run/PersonaField.tsx) lists the personas from `GET /personas`. The choice is kept in `localStorage` under `persona`, applies to scenarios and explorations alike, and is not saved with a scenario.

[DeviceField.tsx](../web/src/run/DeviceField.tsx) appears only when `GET /devices` lists two or more usable devices. The choice is kept in `localStorage` under `device`, and is ignored while that device is not online.

The Explore page posts `{ goal, packageName, persona, maxActions, deviceSerial }` to `/api/explore` through the same `start()`, with a 20-minute timeout. It needs a goal or a persona. The result shows how many problems the agent reported and is never shown as *Passed*. See [api.md](api.md#post-explore).

### Report polling

`RunProvider` also polls `GET /api/report` (every 5 s, or 2 s during a run). The nav status, the backend status on the run board and the Reports page all read from it. [reportStatus.ts](../web/src/run/reportStatus.ts) picks the word to show: the report's `outcome` when it is `PASSED` or `FAILED`, else its `status`. `completed` means the agent finished, so it is shown as *Finished*, not *Passed*. Step verdicts and [assertions](assertions.md) come from the report too, so they are still there after a reload.

The Reports page also shows what the backend adds to the manifest: crashes and freezes from the system log, the persona, and a note when a run was cut short for going in circles. An exploratory run lists its findings, worst first, each with the evidence behind it ([Findings.tsx](../web/src/pages/reports/Findings.tsx)). Once a run ends, its path can be downloaded as a Maestro flow and its findings as Markdown.

---

## 4. Settings page

[web/src/pages/settings/Settings.tsx](../web/src/pages/settings/Settings.tsx) keeps its settings in `localStorage` and pushes them to the backend via `POST /api/config`:

| Setting | Default | Sent to backend? |
|---|---|---|
| `executorInfoId` | — (must select) | ✅ |
| `verdictExecutorInfoId` | empty (no check) | ✅ |
| `llmTemperature` | `0.2` (0 to 1) | ✅ |
| `maxOutputTokens` | empty (model default) | ✅ |
| `maxAgentIterations` | `50` | ✅ |
| `llmMaxAttempts` | `3` | ✅ |
| `parallelToolCalls` | `false` | ✅ |
| `compressHistory` | `true` | ✅ |
| `compressionThreshold` | `8000` | ✅ |
| `logsEnabled` | `true` | ✅ |
| `screenshotsEnabled` | `true` | ✅ |
| `recordingEnabled` | `false` | ✅ |
| `apiBaseUrl` | `http://localhost:8080` | (frontend only) |
| `packageName` | — (must be entered by the user) | (frontend only, used by Home and Explore when starting a run) |

### Models

[useModels.ts](../web/src/pages/settings/useModels.ts) loads the list from `GET /api/models`, so there is no model list in the frontend. **Other model…** takes any `provider:model`. The page turns off the temperature and hides the compression threshold for models that do not support them. Ids saved by older versions are mapped to the current ones.

### API key

The key field belongs to the selected model's provider and says whether a key is already set, and where. Its value is posted to `/api/api-keys` before the settings and then cleared. It is never written to `localStorage`.

`handleSave` validates the form and moves focus to the first invalid field. It then writes everything to `localStorage`, POSTs to `/api/config`, and says whether the backend accepted it.

---

## 5. About page — system overview

[web/src/pages/about/About.tsx](../web/src/pages/about/About.tsx) describes the project and draws the architecture as an ordered list styled in CSS, so it is translated, themed and readable by screen readers.

---

## 6. Internationalisation (i18n)

A minimal, no-dependency i18n layer lives in [web/src/i18n/](../web/src/i18n/):

* **[translations.ts](../web/src/i18n/translations.ts)** — two flat objects `en` and `fr: typeof en`. Using `typeof en` guarantees the French object exposes the same keys at compile time.
* **[useLanguage.ts](../web/src/i18n/useLanguage.ts)** — defines `LanguageCtx`, `LANGUAGE_STORAGE_KEY`, `getInitialLanguage()` (reads `localStorage`, falls back to `navigator.language`), and a `useLanguage()` hook that throws if used outside the provider.
* **[LanguageContext.tsx](../web/src/i18n/LanguageContext.tsx)** — the `LanguageProvider` and the `t()` function. `t('home.testGoalLabel')` walks the dotted key path. Variables interpolate via `{name}` placeholders: `t('home.errServer', { status: 500, message: 'boom' })`.

Switching language is a button in `TopNav` that toggles `en ↔ fr`. The current language is mirrored to `<html lang="…">` and persisted to `localStorage`.

---

## 7. Theming

[web/src/useTheme.ts](../web/src/useTheme.ts) implements light/dark switching:

* A saved choice in `localStorage.theme` wins; otherwise the theme follows `prefers-color-scheme`, including live changes.
* All components share one store, so a toggle updates every consumer at once.
* An inline script in `index.html` sets `<html data-theme="…">` before first paint, which prevents a flash of the wrong theme.

Colors are custom properties defined per theme in [index.css](../web/src/index.css). Components use the tokens and rarely need a `[data-theme='dark']` selector.

---

## 8. Layout chrome

* **[TopNav](../web/src/TopNav.tsx)** — nav links with the last run's status, language toggle, theme toggle. The active route is styled from `aria-current`.
* **[Footer](../web/src/Footer.tsx)** — author and repository links.

---

## 9. Dev proxy → backend

[web/vite.config.ts](../web/vite.config.ts) sets up a single proxy so the frontend can pretend to be same-origin:

```ts
server: {
  proxy: {
    '/api': {
      target: 'http://localhost:8080',
      changeOrigin: true,
      rewrite: (path) => path.replace(/^\/api/, '')
    }
  }
}
```

In the browser, fetches go to `/api/run-test`; Vite forwards them to `http://localhost:8080/run-test`. This sidesteps CORS for local dev.

For deployments, either:
* host the frontend behind the same origin as the backend (recommended), or
* enable CORS on Ktor and let the Settings page's `apiBaseUrl` point at the backend host.

---

## 10. Project structure

```
web/
├── index.html                       # Vite entry HTML
├── package.json
├── tsconfig.json / tsconfig.app.json / tsconfig.node.json
├── vite.config.ts                   # /api → :8080 proxy
├── eslint.config.js
└── src/
    ├── main.tsx                     # createRoot + <App />
    ├── App.tsx                      # router shell
    ├── App.css / index.css          # globals
    ├── firebase.ts                  # Firestore init from VITE_FIREBASE_*
    ├── useTheme.ts                  # shared light/dark store
    ├── usePageTitle.ts
    ├── ui.module.css                # shared buttons and fields
    ├── Icon.tsx
    ├── a11y.test.tsx                # axe + keyboard/focus tests
    ├── TopNav.tsx / Footer.tsx      # each with a .module.css
    ├── run/                         # RunProvider, useRun, personas, verdict parsing
    ├── i18n/
    │   ├── translations.ts          # en / fr dictionaries
    │   ├── useLanguage.ts           # context + hook + storage helpers
    │   └── LanguageContext.tsx      # provider + t() impl
    └── pages/
        ├── home/                    # Home, ScenarioList, StepLine, RunBoard, useDraft, scenarios
        ├── explore/                 # Explore
        ├── reports/                 # Reports, PastReport, ReportBody, RunHistory, Findings, Timeline, format
        ├── settings/
        └── about/
```

---

## 11. Required env vars

Add to `web/.env.local` (Vite reads `VITE_*` automatically):

```
VITE_FIREBASE_API_KEY=...
VITE_FIREBASE_AUTH_DOMAIN=...
VITE_FIREBASE_PROJECT_ID=...
VITE_FIREBASE_STORAGE_BUCKET=...
VITE_FIREBASE_MESSAGING_SENDER_ID=...
VITE_FIREBASE_APP_ID=...
```

Without these, `firebase/app` will throw on init and the Home page won't be able to subscribe to scenarios.

---

## 12. Scripts

From [web/package.json](../web/package.json):

| Script | Action |
|---|---|
| `npm run dev` | Start Vite dev server (default port 5173) with the `/api` proxy |
| `npm run build` | `tsc -b && vite build` — type-check then bundle into `web/dist/` |
| `npm run preview` | Serve the built bundle locally |
| `npm run lint` | Run ESLint over the workspace |
