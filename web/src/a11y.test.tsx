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
  startedAt: '2026-01-01T10:00:00Z',
  endedAt: '2026-01-01T10:01:00Z',
  scenario: 'Sign in works',
  packageName: 'com.example',
  logsEnabled: true,
  screenshotsEnabled: true,
  recordingEnabled: true,
  status: 'completed',
  videoChunks: ['video/1.mp4'],
  events: [
    { index: 1, timestamp: '2026-01-01T10:00:01Z', type: 'tool', toolName: 'tap', args: '{"text":"Sign in"}', result: 'NOT_FOUND: Sign in', resultPrefix: 'NOT_FOUND' },
    { index: 2, timestamp: '2026-01-01T10:00:02Z', type: 'screenshot', screenshotPath: 'screenshots/1.png' },
  ],
};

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
  vi.spyOn(axios, 'get').mockResolvedValue({ data: manifest });
});

describe.each(['en', 'fr'])('accessibility (%s)', (language) => {
  it.each(['/', '/reports', '/settings', '/about', '/missing'])('%s has no axe violations', async (route) => {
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
    vi.spyOn(axios, 'get').mockResolvedValue({ data: { ...manifest, status: 'running', endedAt: null } });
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
});
