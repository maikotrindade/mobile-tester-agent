import type { ReportManifest } from './useRun';

export type ReportStatus = ReportManifest['status'] | 'passed';

/** The word to show for a report. The outcome wins, because a finished agent does not mean a passed test. */
export function reportStatus({ status, outcome }: Pick<ReportManifest, 'status' | 'outcome'>): ReportStatus {
  if (outcome === 'PASSED') return 'passed';
  if (outcome === 'FAILED') return 'failed';
  return status;
}
