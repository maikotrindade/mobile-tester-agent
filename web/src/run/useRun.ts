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
  /** `MISSING` when the agent said nothing about the step, `DISPUTED` when a second model found no proof for its PASS. */
  verdict: 'PASS' | 'FAIL' | 'MISSING' | 'DISPUTED';
  reason: string;
}

export interface AssertionResult {
  id: string;
  passed: boolean;
  detail: string;
}

/** What backs a finding besides the agent's word, strongest first. Set by the backend. */
export type Evidence = 'CRASH' | 'MEASURED' | 'TEXT_ON_SCREEN' | 'SCREENSHOT' | 'NONE';
export type Severity = 'BLOCKER' | 'MAJOR' | 'MINOR' | 'COSMETIC';

export interface Finding {
  number: number;
  title: string;
  severity: Severity;
  screen: string;
  stepsToReproduce: string;
  actual: string;
  expected: string;
  evidence: Evidence;
  screenshotPath?: string | null;
}

/** A crash or a freeze that Android logged. */
export interface AppProblem {
  kind: 'crash' | 'not_responding';
  id: string;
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
  outcome: 'PASSED' | 'FAILED' | 'INCONCLUSIVE' | 'HEALED' | null;
  steps: StepResult[];
  assertions: AssertionResult[];
  error?: string | null;
  model?: string | null;
  /** Model that checked the verdicts of the agent. */
  verdictModel?: string | null;
  usage: { totalTokens: number };
  toolCalls: Record<string, number>;
  videoChunks: string[];
  /** File in the report folder with what the app logged. */
  appLog?: string | null;
  performance?: { frames: number; jankyFrames: number; frameP90Ms: number; frameP95Ms: number; memoryMb?: number | null } | null;
  events: ReportEvent[];
  /** Missing in reports written by an older backend. */
  mode?: 'scenario' | 'explore' | 'replay';
  /** The step of a replay from which the agent took over. */
  healedFrom?: number | null;
  persona?: string | null;
  /** The run was cut short because its actions kept showing the same screens. */
  stuck?: boolean;
  finalOutput?: string | null;
  findings?: Finding[];
  problems?: AppProblem[];
}

export type Report =
  | { state: 'loading' }
  | { state: 'none' }
  | { state: 'unreachable' }
  | { state: 'ready'; manifest: ReportManifest };

/** Stands in for a scenario id when the run is an exploration. */
export const EXPLORATION = 'exploration';

export interface RunRequest {
  scenarioId: string;
  goal: string;
  packageName: string;
  steps: string[];
  /** Id of the persona the agent acts as. */
  persona?: string;
  /** Device to run on. The backend chooses when it is missing. */
  deviceSerial?: string;
  /** Only for an exploration. */
  maxActions?: number;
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
      /** Finds the report of this run. Missing when the request failed, or with an older backend. */
      runId?: string;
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
