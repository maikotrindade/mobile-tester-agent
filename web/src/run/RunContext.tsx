import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import axios from 'axios';
import { parseVerdicts } from './verdicts';
import { EXPLORATION, RunCtx, type Message, type Report, type ReportManifest, type Finding, type Run, type RunRequest } from './useRun';

const TEST_MINUTES = 3;
const EXPLORE_MINUTES = 20;

interface Exploration {
  runId?: string;
  status: ReportManifest['status'];
  summary: string;
  findings: Finding[];
}

function describeError(err: unknown, minutes = TEST_MINUTES): Message {
  if (!axios.isAxiosError(err)) return { key: 'home.errUnexpected' };
  if (err.code === 'ECONNABORTED') return { key: 'home.errTimeout', vars: { minutes } };
  if (err.response) {
    const { status, statusText, data } = err.response;
    const message =
      typeof data === 'string' ? data : data?.message ?? data?.error ?? (data ? JSON.stringify(data) : '');
    // The dev proxy answers with an empty 5xx when nothing listens on :8080.
    if (!message && status >= 500) return { key: 'home.errNetwork' };
    return { key: 'home.errServer', vars: { status, message: message || statusText } };
  }
  return { key: 'home.errNetwork' };
}

function readResult(request: RunRequest, body: string, runId?: string): Run {
  const done = { phase: 'done' as const, request, runId, verdicts: parseVerdicts(body) };
  if (body.startsWith('Test stopped')) return { ...done, outcome: 'stopped', message: { key: 'home.testStopped' } };
  if (/^(Agent failed|Agent finished without result|Something went wrong)/.test(body)) {
    return { ...done, outcome: 'error', message: { key: 'home.errAgent', vars: { message: body } } };
  }
  const total = request.steps.length;
  const failed = [...done.verdicts.values()].filter((v) => !v.passed).length;
  if (failed > 0) return { ...done, outcome: 'failed', message: { key: 'home.runFailed', vars: { failed, total } } };
  const allPassed = request.steps.every((_, i) => done.verdicts.get(i + 1)?.passed);
  if (allPassed) {
    return {
      ...done,
      outcome: 'passed',
      message: total === 1 ? { key: 'home.runPassedOne' } : { key: 'home.runPassed', vars: { total } },
    };
  }
  return {
    ...done,
    outcome: 'unclear',
    message: { key: 'home.runUnclear' },
    summary: body.replace(/^onAgentFinished:\s*/, ''),
  };
}

/** An exploration has no verdicts, so it never counts as passed. */
function readExploration(request: RunRequest, { runId, status, summary, findings }: Exploration): Run {
  const done = { phase: 'done' as const, request, runId, verdicts: new Map() };
  if (status === 'stopped') return { ...done, outcome: 'stopped', message: { key: 'home.testStopped' } };
  if (status === 'failed') return { ...done, outcome: 'error', message: { key: 'home.errAgent', vars: { message: summary } } };
  const count = findings.length;
  return {
    ...done,
    outcome: 'unclear',
    message: count === 0 ? { key: 'explore.doneNone' }
      : count === 1 ? { key: 'explore.doneOne' }
      : { key: 'explore.done', vars: { count } },
    summary,
  };
}

/** Owns the current run and the latest report, so both survive navigation between pages. */
export function RunProvider({ children }: { children: ReactNode }) {
  const [run, setRun] = useState<Run>({ phase: 'idle' });
  const [report, setReport] = useState<Report>({ state: 'loading' });
  const [stopping, setStopping] = useState(false);
  const [stopError, setStopError] = useState<Message | null>(null);
  const lastReport = useRef('');

  const refreshReport = useCallback(async () => {
    let next: Report;
    try {
      const { data } = await axios.get<ReportManifest>('/api/report');
      // The manifest is rewritten during a run; a half-written read arrives as text.
      if (typeof data !== 'object') return;
      next = { state: 'ready', manifest: data };
    } catch (err) {
      const missing = axios.isAxiosError(err) && err.response?.status === 404;
      next = { state: missing ? 'none' : 'unreachable' };
    }
    const serialized = JSON.stringify(next);
    if (serialized === lastReport.current) return;
    lastReport.current = serialized;
    setReport(next);
  }, []);

  const running = run.phase === 'running';
  useEffect(() => {
    let timer = 0;
    let cancelled = false;
    const poll = async () => {
      await refreshReport();
      if (!cancelled) timer = window.setTimeout(poll, running ? 2000 : 5000);
    };
    void poll();
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [running, refreshReport]);

  const start = useCallback(async (request: RunRequest) => {
    const exploring = request.scenarioId === EXPLORATION;
    setStopError(null);
    setRun({ phase: 'running', request, startedAt: Date.now() });
    try {
      const { goal, packageName, steps, persona, maxActions, deviceSerial } = request;
      if (exploring) {
        const body = { goal, packageName, persona, maxActions, deviceSerial };
        const { data } = await axios.post<Exploration>('/api/explore', body, { timeout: EXPLORE_MINUTES * 60_000 });
        setRun(readExploration(request, data));
        return;
      }
      const { data, headers } = await axios.post('/api/run-test', { goal, packageName, steps, persona, deviceSerial }, { timeout: TEST_MINUTES * 60_000 });
      setRun(readResult(request, String(data), headers?.['x-run-id']));
    } catch (err) {
      console.error('Test execution failed:', err);
      setRun({ phase: 'done', request, outcome: 'error', verdicts: new Map(), message: describeError(err, exploring ? EXPLORE_MINUTES : TEST_MINUTES) });
    } finally {
      setStopping(false);
    }
  }, []);

  const stop = useCallback(async () => {
    setStopping(true);
    setStopError(null);
    try {
      await axios.post('/api/stop-test');
      // An attached run ends when its own request returns; a detached one only shows in the report.
      if (!running) {
        await refreshReport();
        setStopping(false);
      }
    } catch (err) {
      console.error('Failed to stop test:', err);
      const nothingRuns = axios.isAxiosError(err) && err.response?.status === 409;
      setStopError(nothingRuns ? { key: 'home.errNotRunning' } : describeError(err));
      setStopping(false);
    }
  }, [running, refreshReport]);

  const detachedRun =
    !running && report.state === 'ready' && report.manifest.status === 'running' ? report.manifest : null;

  return (
    <RunCtx.Provider value={{ run, report, detachedRun, stopping, stopError, start, stop, refreshReport }}>
      {children}
    </RunCtx.Provider>
  );
}
