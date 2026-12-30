import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import styles from './Home.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { useRun } from '../../run/useRun';

function Elapsed({ since }: { since: number }) {
  const [now, setNow] = useState(since);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);
  const seconds = Math.max(0, Math.floor((now - since) / 1000));
  return <>{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</>;
}

interface Props {
  scenarioId: string;
  packageName: string;
  missingApp: boolean;
  /** The scenario changed since the run whose result is showing. */
  edited: boolean;
  runLabel?: string;
  onRun: () => void;
}

/** The departure board: what the run needs, what it is doing, and how it ended. */
export function RunBoard({ scenarioId, packageName, missingApp, edited, runLabel, onRun }: Props) {
  const { t } = useLanguage();
  const { run, report, detachedRun, stopping, stopError, stop } = useRun();

  const running = run.phase === 'running';
  const done = run.phase === 'done' && run.request.scenarioId === scenarioId ? run : null;
  const bad = done && !edited && (done.outcome === 'failed' || done.outcome === 'error');
  const backend =
    report.state === 'loading' ? t('home.backendChecking')
    : report.state === 'unreachable' ? t('home.backendDown')
    : t('home.backendUp');

  return (
    <section className={styles.board} aria-label={t('home.board')}>
      <div className={styles.boardInfo}>
        <dl className={styles.boardFacts}>
          <div>
            <dt>{t('home.app')}</dt>
            <dd>
              {packageName ? <code>{packageName}</code> : (
                <span className={styles.boardAlert}>
                  <Icon name="alert" size={16} />{t('home.appMissing')}. <Link to="/settings">{t('home.setApp')}</Link>
                </span>
              )}
            </dd>
          </div>
          <div>
            <dt>{t('home.backend')}</dt>
            <dd className={report.state === 'unreachable' ? styles.boardAlert : undefined}>
              {report.state === 'unreachable' && <Icon name="alert" size={16} />}
              {backend}
            </dd>
          </div>
          {running && (
            <div>
              <dt>{t('home.elapsed')}</dt>
              <dd className={styles.clock}><Elapsed since={run.startedAt} /></dd>
            </div>
          )}
        </dl>

        {running && (
          <p>
            {run.request.scenarioId !== scenarioId && <>{t('home.otherRunning', { goal: run.request.goal })}. </>}
            <Link to="/reports">{t('home.watchReport')}</Link>
          </p>
        )}
        {done && (
          <p className={bad ? styles.boardAlert : undefined}>
            <Icon name={bad ? 'cross' : done.outcome === 'passed' && !edited ? 'check' : 'alert'} />
            <span>
              <strong>{t(done.message.key, done.message.vars)}</strong>
              {edited && <> {t('home.beforeEdits')}</>}
              {done.outcome !== 'error' && <> <Link to={done.runId ? `/reports/${done.runId}` : '/reports'}>{t('home.viewReport')}</Link></>}
            </span>
          </p>
        )}
        {done?.summary && (
          <details>
            <summary>{t('home.agentSummary')}</summary>
            <p className={styles.summary} tabIndex={0} role="region" aria-label={t('home.agentSummary')}>{done.summary}</p>
          </details>
        )}
        {detachedRun && (
          <p className={styles.detached}>
            <span>{t('home.detached', { goal: detachedRun.scenario })}. <Link to="/reports">{t('home.watchReport')}</Link></span>
            <button type="button" className={ui.button} aria-disabled={stopping || undefined} onClick={() => { if (!stopping) void stop(); }}>
              <Icon name="stop" />{stopping ? t('home.stopping') : t('home.stopTest')}
            </button>
          </p>
        )}
        <div role="alert">
          {missingApp && !packageName && <p className={styles.boardAlert}><Icon name="alert" />{t('home.errPackageName')}</p>}
          {stopError && <p className={styles.boardAlert}><Icon name="alert" />{t(stopError.key, stopError.vars)}</p>}
        </div>
      </div>

      {/* One button for both actions, so focus stays put when the run starts or ends. */}
      <button
        type="button"
        className={`${ui.button} ${ui.signal} ${styles.runButton}`}
        aria-disabled={(running && stopping) || undefined}
        // A double click or a held key must not start a run and stop it again.
        onKeyDown={(e) => { if (e.repeat) e.preventDefault(); }}
        onClick={(e) => {
          if (e.detail > 1) return;
          if (!running) onRun();
          else if (!stopping) void stop();
        }}
      >
        <Icon name={running ? 'stop' : 'play'} />
        {running ? (stopping ? t('home.stopping') : t('home.stopTest')) : runLabel ?? t('home.runTest')}
      </button>
    </section>
  );
}
