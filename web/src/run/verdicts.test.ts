import { describe, it, expect } from 'vitest';
import { parseVerdicts } from './verdicts';

describe('parseVerdicts', () => {
  it('reads one verdict per step', () => {
    const verdicts = parseVerdicts(
      'onAgentFinished: Summary\nStep 1: PASS — Login screen shown\nStep 2: FAIL — "Submit" not found',
    );
    expect(verdicts.get(1)).toEqual({ passed: true, reason: 'Login screen shown' });
    expect(verdicts.get(2)).toEqual({ passed: false, reason: '"Submit" not found' });
  });

  it('reads the first step when it shares a line with the backend prefix', () => {
    expect(parseVerdicts('onAgentFinished: Step 1: PASS — ok').get(1)?.passed).toBe(true);
  });

  it('tolerates markdown and past tense', () => {
    const verdicts = parseVerdicts('- **Step 1:** PASSED - done\n* Step 2: **FAILED** - timed out');
    expect(verdicts.get(1)).toEqual({ passed: true, reason: 'done' });
    expect(verdicts.get(2)).toEqual({ passed: false, reason: 'timed out' });
  });

  it('returns nothing when the summary has no verdicts', () => {
    expect(parseVerdicts('Something went wrong.').size).toBe(0);
  });
});
