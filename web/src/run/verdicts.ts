export interface Verdict {
  passed: boolean;
  reason: string;
}

/**
 * Reads the agent's closing summary, one line per step: `Step 1: PASS — reason`.
 * Tolerates markdown emphasis and list markers. Keys are 1-based step numbers.
 */
export function parseVerdicts(summary: string): Map<number, Verdict> {
  const verdicts = new Map<number, Verdict>();
  const line = /^(?:onAgentFinished:)?[^\w\n]*step\s+(\d+)[^\w\n]*(pass|fail)(?:ed)?\b[\s*:—–-]*(.*)$/gim;
  for (const [, step, word, reason] of summary.matchAll(line)) {
    verdicts.set(Number(step), {
      passed: word.toLowerCase() === 'pass',
      reason: reason.trim(),
    });
  }
  return verdicts;
}
