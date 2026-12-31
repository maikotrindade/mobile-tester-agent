import type { IconName } from '../../Icon';
import type { ReportStatus } from '../../run/reportStatus';

export const statusIcon: Record<ReportStatus, IconName> = {
  running: 'play',
  completed: 'dot',
  passed: 'check',
  healed: 'alert',
  failed: 'cross',
  stopped: 'stop',
};

export const runUrl = (runId: string, what: string) => `/api/runs/${runId}/${what}`;

export const fileUrl = (runId: string, relative: string) => runUrl(runId, `file?path=${encodeURIComponent(relative)}`);

export const formatTime = (iso: string, language: string) => new Date(iso).toLocaleTimeString(language);

export const formatDuration = (ms: number) => {
  const totalSeconds = Math.floor(ms / 1000);
  return `${Math.floor(totalSeconds / 60)}m ${totalSeconds % 60}s`;
};

const FAILED_PREFIXES = ['NOT_VISIBLE', 'NOT_FOUND', 'ERROR', 'TIMEOUT', 'AMBIGUOUS'];

/** The backend splits the prefix off quoted output, which can leave punctuation behind. */
export const cleanPrefix = (prefix?: string | null) => prefix?.replace(/^["{}\s]+|["\s:,]+$/g, '') ?? '';

export const isUnsuccessful = (prefix?: string | null) => FAILED_PREFIXES.includes(cleanPrefix(prefix));

export const tryFormatJson = (raw: string): string => {
  let body = raw.trim();
  if (!body) return raw;

  // perceiveScreen results come wrapped as: `{} "OK: ...payload..."`
  // Strip the leading `{} `, the opening `"<PREFIX>: ` (e.g. "OK: ", "VISIBLE: "), and the trailing `"`.
  let prefixOut = '';
  if (body.startsWith('{} ')) {
    prefixOut = '{} ';
    body = body.slice(3).trim();
  }
  const wrapMatch = body.match(/^"([A-Z_]+):\s*([\s\S]*)"$/);
  if (wrapMatch) {
    prefixOut += `${wrapMatch[1]}: `;
    body = wrapMatch[2].trim();
  }

  // Try whole string first, then after first space (legacy "PREFIX {...}" form).
  const candidates = [body];
  const spaceIdx = body.indexOf(' ');
  if (spaceIdx > 0) candidates.push(body.slice(spaceIdx + 1).trim());
  for (const candidate of candidates) {
    if (!(candidate.startsWith('{') || candidate.startsWith('['))) continue;
    try {
      const extraPrefix = candidate === body ? '' : body.slice(0, spaceIdx) + ' ';
      return prefixOut + extraPrefix + JSON.stringify(JSON.parse(candidate), null, 2);
    } catch {
      // not valid JSON — fall through
    }
  }
  return raw;
};
