import type { ReactNode } from 'react';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { reportStatus } from '../../run/reportStatus';
import type { ReportManifest } from '../../run/useRun';
import { Timeline } from './Timeline';
import { fileUrl, formatDuration, statusIcon } from './format';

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

/** Everything one report says. [children] go below the facts. */
export function ReportBody({ manifest, children }: { manifest: ReportManifest; children?: ReactNode }) {
  const { t, language } = useLanguage();
  const status = reportStatus(manifest);
  const toolCalls = Object.values(manifest.toolCalls).reduce((sum, n) => sum + n, 0);
  const number = (n: number) => n.toLocaleString(language);

  return (
    <>
      <div className={styles.summary}>
        <p className={styles.status} data-status={status}>
          <Icon name={statusIcon[status]} />{t(`status.${status}`)}
        </p>
        <dl className={styles.facts}>
          <div className={styles.factWide}><dt>{t('reports.scenario')}</dt><dd>{manifest.scenario}</dd></div>
          <div><dt>{t('reports.package')}</dt><dd><code>{manifest.packageName}</code></dd></div>
          <div><dt>{t('reports.started')}</dt><dd>{new Date(manifest.startedAt).toLocaleString(language, { dateStyle: 'medium', timeStyle: 'short' })}</dd></div>
          {typeof manifest.durationMs === 'number' && (
            <div><dt>{t('reports.duration')}</dt><dd>{formatDuration(manifest.durationMs)}</dd></div>
          )}
          {manifest.model && <div><dt>{t('reports.model')}</dt><dd><code>{manifest.model}</code></dd></div>}
          <div><dt>{t('reports.toolCalls')}</dt><dd>{number(toolCalls)}</dd></div>
          {manifest.usage.totalTokens > 0 && <div><dt>{t('reports.tokens')}</dt><dd>{number(manifest.usage.totalTokens)}</dd></div>}
        </dl>
        {status === 'completed' && manifest.mode === 'scenario' && <p className={ui.help}>{t('reports.finishedNote')}</p>}
        {manifest.error && <p className={ui.error}><Icon name="alert" />{manifest.error}</p>}
        {children}
      </div>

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
            <video key={chunk} controls muted preload="metadata" src={fileUrl(manifest.runId, chunk)} aria-label={t('reports.recordingLabel', { number: i + 1 })} aria-describedby="recording-note" />
          ))}
        </section>
      )}

      {/* A new run starts with a fresh filter and fresh open rows. */}
      <Timeline key={manifest.startedAt} manifest={manifest} />
    </>
  );
}
