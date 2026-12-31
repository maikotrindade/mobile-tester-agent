import { describe, it, expect, beforeEach, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import axe from 'axe-core';
import axios from 'axios';
import { MemoryRouter } from 'react-router-dom';
import { Shell } from './App';
import { LanguageProvider } from './i18n/LanguageContext';
import { RunProvider } from './run/RunContext';
import type { Scenario } from './pages/home/scenarios';

const scenario: Scenario = {
  id: 'login',
  goal: 'Sign in works',
  steps: [{ id: 1, description: 'Open the app' }, { id: 2, description: 'Tap Sign in' }],
  createdAt: new Date(0),
  updatedAt: new Date(0),
};

vi.mock('./pages/home/scenarios', () => ({
  watchScenarios: (onChange: (list: Scenario[]) => void) => {
    onChange([scenario]);
    return () => {};
  },
  newDraft: () => ({ id: 'new', goal: '', steps: [] }),
  saveDraft: vi.fn(async () => {}),
  deleteScenario: vi.fn(async () => {}),
}));

const manifest = {
  runId: '20260101-100000-000',
  durationMs: 60_000,
  startedAt: '2026-01-01T10:00:00Z',
  endedAt: '2026-01-01T10:01:00Z',
  scenario: 'Sign in works',
  packageName: 'com.example',
  logsEnabled: true,
  screenshotsEnabled: true,
  recordingEnabled: true,
  status: 'completed',
  outcome: 'FAILED',
  mode: 'scenario',
  steps: [
    { step: 1, text: 'Open the app', verdict: 'PASS', reason: 'home shown' },
    { step: 2, text: 'Tap Sign in', verdict: 'FAIL', reason: 'button not found' },
    { step: 3, text: 'Check the profile', verdict: 'MISSING', reason: '' },
  ],
  assertions: [{ id: 'stayed-in-app', passed: true, detail: 'never left com.example' }],
  model: 'test-model',
  usage: { totalTokens: 12345 },
  toolCalls: { tap: 2, wait: 1 },
  videoChunks: ['video/1.mp4'],
  events: [
    { index: 1, timestamp: '2026-01-01T10:00:01Z', type: 'tool', toolName: 'tap', args: '{"text":"Sign in"}', result: 'NOT_FOUND: Sign in', resultPrefix: 'NOT_FOUND' },
    { index: 2, timestamp: '2026-01-01T10:00:02Z', type: 'screenshot', screenshotPath: 'screenshots/1.png' },
  ],
};

const summary = { ...manifest, stepsPassed: 1, stepsTotal: 3, assertionsPassed: 1, assertionsTotal: 1 };
const history = [summary, { ...summary, runId: '20251231-100000-000', scenario: 'Search works', outcome: 'PASSED', stepsPassed: 3 }];

/** Answers like the backend: the latest report, the list of runs, or one of them. */
const serve = (latest: object = manifest) => vi.spyOn(axios, 'get').mockImplementation(async (url) => {
  if (url === '/api/report') return { data: latest };
  if (url === '/api/runs') return { data: history };
  const run = history.find((r) => url === `/api/runs/${r.runId}`);
  if (run) return { data: { ...manifest, ...run } };
  throw Object.assign(new Error('missing'), { isAxiosError: true, response: { status: 404 } });
});

const catalog = {
  providers: [
    { id: 'anthropic', name: 'Anthropic', keyEnv: 'CLAUDE_API_KEY', keySource: null, models: [
      { id: 'anthropic:claude-opus-5-6', name: 'claude-opus-5-6', supportsTemperature: false, supportsCompression: false },
      { id: 'anthropic:claude-opus-4-7', name: 'claude-opus-4-7', supportsTemperature: false, supportsCompression: true },
    ] },
    { id: 'ollama', name: 'Ollama (local)', keyEnv: null, keySource: null, models: [
      { id: 'ollama:qwen3:0.6b', name: 'qwen3:0.6b', supportsTemperature: true, supportsCompression: true },
    ] },
  ],
  aliases: { Opus47: 'anthropic:claude-opus-4-7' },
};

const personas = [
  { id: 'large-text', name: 'Rosa', profile: 'Low vision', goal: 'Read every screen' },
];

const devices = [
  { serial: 'emulator-5554', state: 'device', model: 'Pixel 9 Pro' },
  { serial: 'phone', state: 'device', model: null },
  { serial: 'old', state: 'offline', model: null },
];

async function show(route: string) {
  await act(async () => {
    render(
      <LanguageProvider>
        <RunProvider>
          <MemoryRouter initialEntries={[route]}><Shell /></MemoryRouter>
        </RunProvider>
      </LanguageProvider>,
    );
  });
}

async function violations() {
  // jsdom has no layout, so contrast is checked in a browser instead.
  const { violations: found } = await axe.run(document, { rules: { 'color-contrast': { enabled: false } } });
  return found.map((v) => `${v.id}: ${v.nodes.map((n) => n.html).join(' | ')}`);
}

beforeEach(() => {
  cleanup();
  localStorage.clear();
  document.title = 'Mobile Tester';
  window.scrollTo = vi.fn();
  vi.restoreAllMocks();
  serve();
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url) => Response.json(
    url === '/api/personas' ? personas : url === '/api/devices' ? devices : catalog,
  ));
});

describe.each(['en', 'fr'])('accessibility (%s)', (language) => {
  it.each(['/', '/explore', '/reports', '/reports/20251231-100000-000', '/reports/gone', '/settings', '/about', '/missing'])('%s has no axe violations', async (route) => {
    localStorage.setItem('language', language);
    await show(route);
    expect(await violations()).toEqual([]);
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
  });
});

describe('running a scenario', () => {
  it('puts each verdict on its step and announces the result', async () => {
    localStorage.setItem('packageName', 'com.example');
    const post = vi.spyOn(axios, 'post').mockResolvedValue({
      data: 'onAgentFinished: Step 1: PASS — opened\nStep 2: FAIL — button not found',
    });
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: /^Sign in works/ }));
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Run test' })); });

    expect(post.mock.calls[0][1]).toEqual({
      goal: 'Sign in works', packageName: 'com.example', steps: ['Open the app', 'Tap Sign in'],
    });
    await waitFor(() => expect(screen.getAllByText('Failed: 1 of 2 steps').length).toBeGreaterThan(0));
    expect(screen.getByRole('textbox', { name: 'Step 1' })).toHaveAccessibleDescription(/Passed · opened/);
    expect(screen.getByRole('textbox', { name: 'Step 2' })).toHaveAccessibleDescription(/Failed · button not found/);
    expect(await violations()).toEqual([]);
  });

  it('names the missing goal and moves focus to it', async () => {
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: 'New scenario' }));
    fireEvent.click(screen.getByRole('button', { name: 'Run test' }));
    const goal = screen.getByRole('textbox', { name: 'Goal' });
    expect(goal).toHaveFocus();
    expect(goal).toBeInvalid();
    expect(goal).toHaveAccessibleDescription('Enter a goal for this test');
    expect(await violations()).toEqual([]);
  });

  it('asks before deleting and returns focus when cancelled', async () => {
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: 'Delete scenario: Sign in works' }));
    const confirm = screen.getByRole('group', { name: /cannot be undone/ });
    expect(await violations()).toEqual([]);
    fireEvent.click(within(confirm).getByRole('button', { name: 'Keep' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Delete scenario: Sign in works' })).toHaveFocus());
  });
});

describe('a run this page is not waiting for', () => {
  beforeEach(() => {
    serve({ ...manifest, status: 'running', outcome: null, endedAt: null, durationMs: null });
  });

  it.each(['/', '/reports'])('can be stopped from %s, and a failed stop is explained', async (route) => {
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } });
    vi.spyOn(console, 'error').mockImplementation(() => {});
    const post = vi.spyOn(axios, 'post').mockRejectedValue(conflict);
    await show(route);
    if (route === '/') fireEvent.click(screen.getByRole('button', { name: /^Sign in works/ }));
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Stop test' })); });
    expect(post).toHaveBeenCalledWith('/api/stop-test');
    expect(screen.getAllByRole('alert').map((n) => n.textContent).join()).toMatch(/No test is running/);
    expect(await violations()).toEqual([]);
  });
});

describe('the report', () => {
  it('shows the verdict of every step and assertion, without a run in this session', async () => {
    await show('/reports');
    const steps = within(screen.getByRole('region', { name: 'Step results' })).getAllByRole('listitem');
    expect(steps.map((li) => li.textContent)).toEqual([
      '1Open the appPassed · home shown',
      '2Tap Sign inFailed · button not found',
      '3Check the profileNo verdict',
    ]);
    expect(within(screen.getByRole('region', { name: 'Assertions' })).getByText(/never left/)).toBeVisible();
    expect(screen.getByText('12,345')).toBeVisible();
    expect(screen.getAllByText('Failed', { exact: true })[0]).toBeVisible();
  });

  it('does not call a finished run passed when a verdict is missing', async () => {
    serve({ ...manifest, outcome: 'INCONCLUSIVE' });
    await show('/reports');
    expect(screen.getByText(/gave no verdict for at least one step/)).toBeVisible();
  });
});

describe('the run history', () => {
  it('opens an earlier run with its own evidence', async () => {
    await show('/reports');
    const runs = within(screen.getByRole('region', { name: 'Runs' }));
    expect(runs.getByText('2 of 4 checks passed')).toBeVisible();
    expect(runs.getAllByRole('link')[0]).toHaveAttribute('aria-current', 'page');
    await act(async () => { fireEvent.click(runs.getByRole('link', { name: /^Search works/ })); });
    expect(screen.getByRole('heading', { level: 1, name: 'Run report' })).toHaveFocus();
    expect(screen.getByAltText(/Device screen/)).toHaveAttribute('src', '/api/runs/20251231-100000-000/file?path=screenshots%2F1.png');
  });

  it('says so when a run is no longer kept', async () => {
    await show('/reports/gone');
    expect(screen.getByText(/no longer kept/)).toBeVisible();
  });
});

describe('exploring an app', () => {
  const explore = () => act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Explore' })); });

  it('needs a goal or a persona', async () => {
    localStorage.setItem('packageName', 'com.example');
    const post = vi.spyOn(axios, 'post');
    await show('/explore');
    await explore();
    const goal = screen.getByRole('textbox', { name: 'Goal' });
    expect(goal).toHaveFocus();
    expect(goal).toBeInvalid();
    expect(post).not.toHaveBeenCalled();
    expect(await violations()).toEqual([]);
  });

  it('sends the persona and reports findings without calling the run passed', async () => {
    localStorage.setItem('packageName', 'com.example');
    const post = vi.spyOn(axios, 'post').mockResolvedValue({
      data: { status: 'completed', summary: 'Goal: REACHED', stuck: false, findings: [], problems: [] },
    });
    await show('/explore');
    fireEvent.change(screen.getByRole('combobox', { name: 'Persona' }), { target: { value: 'large-text' } });
    await explore();
    expect(post).toHaveBeenCalledWith(
      '/api/explore',
      { goal: 'Read every screen', packageName: 'com.example', persona: 'large-text', maxActions: 30 },
      { timeout: 1_200_000 },
    );
    expect(screen.getAllByText(/no problem reported/).length).toBeGreaterThan(0);
    expect(screen.queryByText(/Passed/)).toBeNull();
    expect(await violations()).toEqual([]);
  });

  it('runs a scenario as the persona chosen before', async () => {
    localStorage.setItem('packageName', 'com.example');
    localStorage.setItem('persona', 'large-text');
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: 'Step 1: PASS\nStep 2: PASS' });
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: /^Sign in works/ }));
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Run test' })); });
    expect(post.mock.calls[0][1]).toMatchObject({ persona: 'large-text' });
  });

  it.each([
    ['its own report', { 'x-run-id': '20251231-100000-000' }, '/reports/20251231-100000-000'],
    ['the latest report when the backend sends no id', {}, '/reports'],
  ])('links a finished run to %s', async (_, headers, href) => {
    localStorage.setItem('packageName', 'com.example');
    vi.spyOn(axios, 'post').mockResolvedValue({ data: 'Step 1: PASS\nStep 2: PASS', headers });
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: /^Sign in works/ }));
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Run test' })); });
    expect(screen.getByRole('link', { name: 'View the report' })).toHaveAttribute('href', href);
  });

  it('runs on the chosen device, and offers only those that are online', async () => {
    localStorage.setItem('packageName', 'com.example');
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: 'Step 1: PASS\nStep 2: PASS' });
    await show('/');
    fireEvent.click(screen.getByRole('button', { name: /^Sign in works/ }));
    const device = screen.getByRole('combobox', { name: 'Device' });
    expect(within(device).getAllByRole('option').map((o) => o.textContent)).toEqual(['Chosen by the backend', 'Pixel 9 Pro (emulator-5554)', 'phone']);
    fireEvent.change(device, { target: { value: 'phone' } });
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Run test' })); });
    expect(post.mock.calls[0][1]).toMatchObject({ deviceSerial: 'phone' });
  });
});

describe('an exploratory report', () => {
  it('lists findings worst first, with crashes and exports', async () => {
    const finding = {
      number: 1, title: 'Label is cut', severity: 'MINOR', screen: 'Home', stepsToReproduce: '1. Open',
      actual: 'Cut', expected: 'Whole', evidence: 'SCREENSHOT', screenshotPath: 'screenshots/1.png',
    };
    serve({
      ...manifest, mode: 'explore', persona: 'large-text', stuck: true, finalOutput: 'Goal: REACHED',
      findings: [finding, { ...finding, number: 2, title: 'Save crashes', severity: 'BLOCKER', evidence: 'CRASH' }],
      problems: [{ kind: 'crash', id: 'crash-1', detail: 'boom' }],
    });
    await show('/reports');
    const list = screen.getByRole('region', { name: 'Findings (2)' });
    expect(within(list).getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual(['Save crashes', 'Label is cut']);
    expect(screen.getByRole('region', { name: 'Crashes and freezes' })).toHaveTextContent('The app crashed boom');
    expect(screen.getByRole('link', { name: 'Download as a Maestro flow' })).toHaveAttribute('href', '/api/runs/20260101-100000-000/flow');
    expect(await violations()).toEqual([]);
  });
});

describe('a replay report', () => {
  it('says that no model was used', async () => {
    serve({ ...manifest, mode: 'replay', model: null });
    await show('/reports');
    expect(screen.getByText('None: repeats a recorded run')).toBeVisible();
    expect(await violations()).toEqual([]);
  });

  it('shows why a second model does not accept a passed step', async () => {
    const steps = [{ step: 1, text: 'Check the profile', verdict: 'DISPUTED', reason: 'still on Login' }];
    serve({ ...manifest, outcome: 'INCONCLUSIVE', steps, verdictModel: 'claude-opus-5-6' });
    await show('/reports');
    expect(screen.getByText('Not proven')).toBeVisible();
    expect(screen.getByText(/still on Login/)).toBeVisible();
    expect(screen.getByText('claude-opus-5-6')).toBeVisible();
    expect(await violations()).toEqual([]);
  });

  it('does not call a healed run passed', async () => {
    serve({ ...manifest, mode: 'replay', outcome: 'HEALED', healedFrom: 3 });
    await show('/reports');
    expect(screen.getByText('Healed')).toBeVisible();
    expect(screen.getByText(/The agent took over at step 3/)).toBeVisible();
    expect(screen.queryByText('None: repeats a recorded run')).toBeNull();
    expect(await violations()).toEqual([]);
  });
});

describe('navigation', () => {
  it('moves focus to the new page heading and updates the title', async () => {
    await show('/');
    fireEvent.click(screen.getByRole('link', { name: 'Settings' }));
    expect(screen.getByRole('heading', { level: 1, name: 'Settings' })).toHaveFocus();
    expect(document.title).toBe('Settings · Mobile Tester');
  });
});

describe('settings', () => {
  it('marks the invalid field and focuses it', async () => {
    await show('/settings');
    fireEvent.click(screen.getByRole('button', { name: 'Save settings' }));
    const model = screen.getByRole('combobox', { name: 'Model' });
    expect(model).toHaveFocus();
    expect(model).toBeInvalid();
    expect(await violations()).toEqual([]);
  });

  const sent = (path: string) => vi.mocked(fetch).mock.calls
    .filter(([url]) => url === path).map(([, init]) => JSON.parse(String(init?.body)));
  const save = () => act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Save settings' })); });

  it('sends the key once and keeps it out of the browser', async () => {
    await show('/settings');
    fireEvent.change(screen.getByRole('combobox', { name: 'Model' }), { target: { value: 'anthropic:claude-opus-5-6' } });
    expect(screen.getByRole('slider', { name: 'Temperature' })).toBeDisabled();
    expect(screen.queryByRole('spinbutton', { name: /Compress above/ })).toBeNull();
    const key = screen.getByLabelText('Anthropic API key');
    fireEvent.change(key, { target: { value: 'secret-value' } });
    fireEvent.change(screen.getByRole('combobox', { name: /Second model/ }), { target: { value: 'anthropic:claude-opus-5-6' } });
    expect(await violations()).toEqual([]);
    await save();

    expect(sent('/api/api-keys')).toEqual([{ provider: 'anthropic', apiKey: 'secret-value' }]);
    expect(sent('/api/config')).toMatchObject([{ executorInfoId: 'anthropic:claude-opus-5-6', verdictExecutorInfoId: 'anthropic:claude-opus-5-6', maxOutputTokens: null, llmMaxAttempts: 3 }]);
    expect(JSON.stringify(sent('/api/config'))).not.toContain('secret-value');
    expect(JSON.stringify({ ...localStorage })).not.toContain('secret-value');
    expect(key).toHaveValue('');
  });

  it('selects the current model for an id saved by an older version', async () => {
    localStorage.setItem('executorInfoId', 'Opus47');
    localStorage.setItem('llmTemperature', '10');
    await show('/settings');
    expect(screen.getByRole('combobox', { name: 'Model' })).toHaveValue('anthropic:claude-opus-4-7');
    await save();
    expect(sent('/api/config')).toMatchObject([{ executorInfoId: 'anthropic:claude-opus-4-7', llmTemperature: 1 }]);
  });

  it('accepts a model that is not in the list', async () => {
    await show('/settings');
    fireEvent.change(screen.getByRole('combobox', { name: 'Model' }), { target: { value: 'custom' } });
    fireEvent.change(screen.getByRole('textbox', { name: 'Model ID' }), { target: { value: 'ollama:new:1b' } });
    expect(await violations()).toEqual([]);
    await save();
    expect(sent('/api/config')).toMatchObject([{ executorInfoId: 'ollama:new:1b' }]);
  });

  it('explains a missing backend and keeps the saved model', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    vi.mocked(fetch).mockRejectedValue(new TypeError('offline'));
    localStorage.setItem('executorInfoId', 'ollama:qwen3:0.6b');
    await show('/settings');
    expect(screen.getByRole('alert')).toHaveTextContent(/could not be loaded/);
    expect(screen.getByRole('combobox', { name: 'Model' })).toHaveValue('ollama:qwen3:0.6b');
    expect(await violations()).toEqual([]);
  });
});
