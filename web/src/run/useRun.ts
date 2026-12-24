import { createContext, useContext } from 'react';
import type { TranslationKey } from '../i18n/useLanguage';
import type { Verdict } from './verdicts';

export interface ReportEvent {
  index: number;
  timestamp: string;
  type: 'tool' | 'screenshot' | 'log' | 'crash';
  toolName?: string | null;
  args?: string | null;
  result?: string | null;
  resultPrefix?: string | null;
  screenshotPath?: string | null;
  message?: string | null;
}

export interface StepResult {
  step: number;
  text: string;
  /** `MISSING` when the agent said nothing about the step. */
  verdict: 'PASS' | 'FAIL' | 'MISSING';
  reason: string;
}

export interface AssertionResult {
  id: string;
  passed: boolean;
  detail: string;
}

export interface ReportManifest {
  runId: string;
  startedAt: string;
  endedAt?: string | null;
  durationMs?: number | null;
  scenario: string;
  packageName: string;
  logsEnabled: boolean;
  screenshotsEnabled: boolean;
  recordingEnabled: boolean;
  /** `completed` means the agent finished, not that every step passed. */
  status: 'running' | 'completed' | 'failed' | 'stopped';
  /** Null during a run, and for an exploration, which has no steps to pass. */
  outcome: 'PASSED' | 'FAILED' | 'INCONCLUSIVE' | null;
  mode: 'scenario' | 'explore';
  steps: StepResult[];
  assertions: AssertionResult[];
  error?: string | null;
  model?: string | null;
  usage: { totalTokens: number };
  toolCalls: Record<string, number>;
  videoChunks: string[];
  events: ReportEvent[];
}

export type Report =
  | { state: 'loading' }
  | { state: 'none' }
  | { state: 'unreachable' }
  | { state: 'ready'; manifest: ReportManifest };

export interface RunRequest {
  scenarioId: string;
  goal: string;
  packageName: string;
  steps: string[];
}

/** A message kept as a key so it follows the language toggle. */
export interface Message {
  key: TranslationKey;
  vars?: Record<string, string | number>;
}

export type Run =
  | { phase: 'idle' }
  | { phase: 'running'; request: RunRequest; startedAt: number }
  | {
      phase: 'done';
      request: RunRequest;
      outcome: 'passed' | 'failed' | 'unclear' | 'stopped' | 'error';
      verdicts: Map<number, Verdict>;
      message: Message;
      /** Raw agent summary, shown when no verdict could be read from it. */
      summary?: string;
    };

export interface RunContextValue {
  run: Run;
  report: Report;
  /** The backend is on a run this page is not waiting for: started before a reload, or past the timeout. */
  detachedRun: ReportManifest | null;
  stopping: boolean;
  stopError: Message | null;
  start: (request: RunRequest) => Promise<void>;
  stop: () => Promise<void>;
  refreshReport: () => Promise<void>;
}

export const RunCtx = createContext<RunContextValue | null>(null);

export function useRun(): RunContextValue {
  const ctx = useContext(RunCtx);
  if (!ctx) throw new Error('useRun must be used within a RunProvider');
  return ctx;
}
