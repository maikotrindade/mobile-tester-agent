import { useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon, type IconName } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { reportStatus, type ReportStatus } from '../../run/reportStatus';
import { useRun, type ReportManifest } from '../../run/useRun';
import { usePageTitle } from '../../usePageTitle';
import { Findings, Problems } from './Findings';
import { Timeline } from './Timeline';
import { fileUrl, formatDuration } from './format';

const statusIcon: Record<ReportStatus, IconName> = {
  running: 'play',
  completed: 'dot',
  passed: 'check',
  failed: 'cross',
  stopped: 'stop',
};

/** One step or assertion. [passed] is null when nothing was concluded about it. */
function Result({ marker, name, detail, passed }: { marker: ReactNode; name: string; detail: string; passed: boolean | null }) {
  const { t } = useLanguage();
  const verdict = passed === null ? undefined : passed ? 'passed' : 'failed';
  return (
    <li>
      <span className={styles.verdictNumber} data-verdict={verdict}>{marker}</span>
      <span>{name}</span>
      <span className={styles.verdictResult} data-verdict={verdict}>
        {passed === null ? t('reports.noVerdict') : (
          <>
            <Icon name={passed ? 'check' : 'cross'} size={16} />
            <span><strong>{passed ? t('home.stepPassed') : t('home.stepFailed')}</strong>{detail && ` · ${detail}`}</span>
          </>
        )}
      </span>
    </li>
  );
}

function ReportBody({ manifest }: { manifest: ReportManifest }) {
  const { t, language } = useLanguage();
  const { run, detachedRun, stopping, stopError, stop } = useRun();

  const status = reportStatus(manifest);
  const toolCalls = Object.values(manifest.toolCalls).reduce((sum, n) => sum + n, 0);
  const number = (n: number) => n.toLocaleString(language);

  const exploring = manifest.mode === 'explore';
  const problems = manifest.problems ?? [];
  const findings = manifest.findings ?? [];
  const hasPath = manifest.status !== 'running' && manifest.events.some((e) => e.type === 'tool');

  return (
    <>
      <div className={styles.summary}>
        <p className={styles.status} data-status={status}>
          <Icon name={statusIcon[status]} />{t(`status.${status}`)}
        </p>
        <dl className={styles.facts}>
          <div className={styles.factWide}><dt>{t(exploring ? 'home.testGoalLabel' : 'reports.scenario')}</dt><dd>{manifest.scenario}</dd></div>
          <div><dt>{t('reports.package')}</dt><dd><code>{manifest.packageName}</code></dd></div>
          {manifest.persona && <div><dt>{t('reports.persona')}</dt><dd>{manifest.persona}</dd></div>}
          <div><dt>{t('reports.started')}</dt><dd>{new Date(manifest.startedAt).toLocaleString(language, { dateStyle: 'medium', timeStyle: 'short' })}</dd></div>
          {manifest.endedAt && (
            <div><dt>{t('reports.duration')}</dt><dd>{formatDuration(manifest.startedAt, manifest.endedAt)}</dd></div>
          )}
          {manifest.model && <div><dt>{t('reports.model')}</dt><dd><code>{manifest.model}</code></dd></div>}
          <div><dt>{t('reports.toolCalls')}</dt><dd>{number(toolCalls)}</dd></div>
          {manifest.usage.totalTokens > 0 && <div><dt>{t('reports.tokens')}</dt><dd>{number(manifest.usage.totalTokens)}</dd></div>}
        </dl>
        {status === 'completed' && !exploring && <p className={ui.help}>{t('reports.finishedNote')}</p>}
        {manifest.error && <p className={ui.error}><Icon name="alert" />{manifest.error}</p>}
        {(run.phase === 'running' || detachedRun) && (
          <button type="button" className={ui.button} aria-disabled={stopping || undefined} onClick={() => { if (!stopping) void stop(); }}>
            <Icon name="stop" />{stopping ? t('home.stopping') : t('home.stopTest')}
          </button>
        )}
        {manifest.stuck && <p className={styles.stuck}><Icon name="alert" />{t('reports.stuck')}</p>}
        {hasPath && (
          <p className={styles.exports}>
            <a href="/api/report/flow" download="flow.yaml">{t('reports.exportFlow')}</a>
            {findings.length > 0 && <a href="/api/report/findings" download="findings.md">{t('reports.exportFindings')}</a>}
          </p>
        )}
        <div role="alert">
          {stopError && <p className={ui.error}><Icon name="alert" />{t(stopError.key, stopError.vars)}</p>}
        </div>
      </div>

      {problems.length > 0 && <Problems problems={problems} />}
      {exploring && manifest.finalOutput && (
        <section aria-labelledby="agent-summary-title">
          <h2 id="agent-summary-title">{t('reports.agentSummary')}</h2>
          <p className={styles.agentSummary}>{manifest.finalOutput}</p>
        </section>
      )}
      {exploring && <Findings findings={findings} running={manifest.status === 'running'} />}

      {manifest.steps.length > 0 && manifest.status !== 'running' && (
        <section aria-labelledby="verdicts-title">
          <h2 id="verdicts-title">{t('reports.verdicts')}</h2>
          <ol className={styles.verdicts}>
            {manifest.steps.map((step) => (
              <Result key={step.step} marker={step.step} name={step.text} detail={step.reason}
                passed={step.verdict === 'MISSING' ? null : step.verdict === 'PASS'} />
            ))}
          </ol>
        </section>
      )}

      {manifest.assertions.length > 0 && (
        <section aria-labelledby="assertions-title">
          <h2 id="assertions-title">{t('reports.assertions')}</h2>
          <p className={ui.help}>{t('reports.assertionsNote')}</p>
          <ul className={styles.verdicts}>
            {manifest.assertions.map((a) => (
              <Result key={a.id} marker={<Icon name={a.passed ? 'check' : 'cross'} size={16} />} name={a.id} detail={a.detail} passed={a.passed} />
            ))}
          </ul>
        </section>
      )}

      {manifest.recordingEnabled && manifest.videoChunks.length > 0 && (
        <section aria-labelledby="recording-title" className={styles.recording}>
          <h2 id="recording-title">{t('reports.recording')}</h2>
          <p id="recording-note" className={ui.help}>{t('reports.recordingNote')}</p>
          {manifest.videoChunks.map((chunk, i) => (
            <video key={chunk} controls muted preload="metadata" src={fileUrl(chunk)} aria-label={t('reports.recordingLabel', { number: i + 1 })} aria-describedby="recording-note" />
          ))}
        </section>
      )}

      {/* A new run starts with a fresh filter and fresh open rows. */}
      <Timeline key={manifest.startedAt} manifest={manifest} />
    </>
  );
}

const Reports = () => {
  const { t } = useLanguage();
  usePageTitle(t('reports.title'));
  const { report, refreshReport } = useRun();
  const [refreshing, setRefreshing] = useState(false);

  const refresh = async () => {
    setRefreshing(true);
    await refreshReport();
    setRefreshing(false);
  };

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1 tabIndex={-1}>{t('reports.title')}</h1>
        <div role="status">
          {report.state === 'loading' && <p>{t('reports.loading')}</p>}
          {report.state === 'unreachable' && <p className={ui.error}><Icon name="alert" />{t('reports.loadFailed')}</p>}
        </div>
        {report.state === 'ready' && (
          <button type="button" className={ui.button} onClick={refresh} aria-busy={refreshing}>{t('reports.refresh')}</button>
        )}
      </div>

      {report.state === 'unreachable' && (
        <button type="button" className={ui.button} onClick={refresh} aria-busy={refreshing}>{t('reports.retry')}</button>
      )}
      {report.state === 'none' && (
        <div className={styles.none}>
          <h2>{t('reports.emptyTitle')}</h2>
          <p>{t('reports.empty')}</p>
          <Link to="/" className={`${ui.button} ${ui.signal}`}>{t('reports.emptyCta')}</Link>
        </div>
      )}
      {report.state === 'ready' && <ReportBody manifest={report.manifest} />}
    </div>
  );
};

export default Reports;
