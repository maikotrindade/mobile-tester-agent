import { useEffect, useState } from 'react';
import axios from 'axios';
import { Link } from 'react-router-dom';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { reportStatus } from '../../run/reportStatus';
import type { ReportManifest } from '../../run/useRun';
import { formatDuration, statusIcon } from './format';

interface RunSummary extends Pick<ReportManifest, 'runId' | 'startedAt' | 'scenario' | 'status' | 'outcome' | 'mode'> {
  durationMs: number | null;
  stepsPassed: number;
  stepsTotal: number;
  assertionsPassed: number;
  assertionsTotal: number;
}

/** Every run the backend kept, newest first. [refreshKey] changes when the list may have. */
export function RunHistory({ currentId, refreshKey }: { currentId?: string; refreshKey: string }) {
  const { t, language } = useLanguage();
  const [runs, setRuns] = useState<RunSummary[] | 'failed' | null>(null);

  useEffect(() => {
    let cancelled = false;
    axios.get<RunSummary[]>('/api/runs')
      .then(({ data }) => { if (!cancelled) setRuns(data); })
      .catch(() => { if (!cancelled) setRuns('failed'); });
    return () => { cancelled = true; };
  }, [refreshKey]);

  if (runs === null || runs.length === 0) return null;

  return (
    <section aria-labelledby="history-title">
      <h2 id="history-title">{t('reports.history')}</h2>
      {runs === 'failed' ? (
        <p className={ui.error}><Icon name="alert" />{t('reports.historyFailed')}</p>
      ) : (
        <ul className={styles.history}>
          {runs.map((run) => {
            const status = reportStatus(run);
            const passed = run.stepsPassed + run.assertionsPassed;
            const total = run.stepsTotal + run.assertionsTotal;
            return (
              <li key={run.runId}>
                <span className={styles.historyStatus} data-status={status}>
                  <Icon name={statusIcon[status]} size={16} />{t(`status.${status}`)}
                </span>
                <Link to={`/reports/${run.runId}`} aria-current={run.runId === currentId ? 'page' : undefined}>
                  {run.scenario}
                  <span className={ui.hidden}>, </span>
                  <time dateTime={run.startedAt}>
                    {new Date(run.startedAt).toLocaleString(language, { dateStyle: 'medium', timeStyle: 'medium' })}
                  </time>
                </Link>
                <span className={styles.historyFacts}>
                  {total > 0 && run.status !== 'running' && <span>{t('reports.checksPassed', { passed, total })}</span>}
                  {run.durationMs !== null && <span>{formatDuration(run.durationMs)}</span>}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
