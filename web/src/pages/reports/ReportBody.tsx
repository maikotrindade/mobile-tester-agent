import type { ReactNode } from 'react';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { reportStatus } from '../../run/reportStatus';
import type { ReportManifest } from '../../run/useRun';
import { Findings, Problems } from './Findings';
import { Timeline } from './Timeline';
import { fileUrl, formatDuration, runUrl, statusIcon } from './format';

/** One step or assertion. [passed] is null when nothing was concluded about it, or when a second model disputes it. */
function Result({ marker, name, detail, passed, disputed }: { marker: ReactNode; name: string; detail: string; passed: boolean | null; disputed?: boolean }) {
  const { t } = useLanguage();
  const verdict = passed === null ? undefined : passed ? 'passed' : 'failed';
  return (
    <li>
      <span className={styles.verdictNumber} data-verdict={verdict}>{marker}</span>
      <span>{name}</span>
      <span className={styles.verdictResult} data-verdict={verdict}>
        {disputed ? (
          <>
            <Icon name="alert" size={16} />
            <span><strong>{t('reports.disputed')}</strong> · {detail}</span>
          </>
        ) : passed === null ? t('reports.noVerdict') : (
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
          {typeof manifest.durationMs === 'number' && (
            <div><dt>{t('reports.duration')}</dt><dd>{formatDuration(manifest.durationMs)}</dd></div>
          )}
          {manifest.model && <div><dt>{t('reports.model')}</dt><dd><code>{manifest.model}</code></dd></div>}
          {manifest.verdictModel && <div><dt>{t('reports.verdictModel')}</dt><dd><code>{manifest.verdictModel}</code></dd></div>}
          {manifest.mode === 'replay' && !manifest.healedFrom && <div><dt>{t('reports.model')}</dt><dd>{t('reports.replayed')}</dd></div>}
          <div><dt>{t('reports.toolCalls')}</dt><dd>{number(toolCalls)}</dd></div>
          {manifest.usage.totalTokens > 0 && <div><dt>{t('reports.tokens')}</dt><dd>{number(manifest.usage.totalTokens)}</dd></div>}
          {manifest.performance && (
            <div>
              <dt>{t('reports.slowFrames')}</dt>
              <dd>{t('reports.slowFramesValue', { percent: Math.round((100 * manifest.performance.jankyFrames) / manifest.performance.frames), total: number(manifest.performance.frames) })}</dd>
            </div>
          )}
          {typeof manifest.performance?.memoryMb === 'number' && <div><dt>{t('reports.memory')}</dt><dd>{number(manifest.performance.memoryMb)} MB</dd></div>}
        </dl>
        {status === 'completed' && !exploring && <p className={ui.help}>{t('reports.finishedNote')}</p>}
        {manifest.healedFrom && <p className={styles.stuck}><Icon name="alert" />{t('reports.healed', { step: manifest.healedFrom })}</p>}
        {manifest.error && <p className={ui.error}><Icon name="alert" />{manifest.error}</p>}
        {manifest.stuck && <p className={styles.stuck}><Icon name="alert" />{t('reports.stuck')}</p>}
        {hasPath && (
          <p className={styles.exports}>
            <a href={runUrl(manifest.runId, 'flow')} download="flow.yaml">{t('reports.exportFlow')}</a>
            {manifest.appLog && <a href={fileUrl(manifest.runId, manifest.appLog)} download="app-log.txt">{t('reports.appLog')}</a>}
            {findings.length > 0 && <a href={runUrl(manifest.runId, 'findings')} download="findings.md">{t('reports.exportFindings')}</a>}
          </p>
        )}
        {children}
      </div>

      {problems.length > 0 && <Problems problems={problems} />}
      {exploring && manifest.finalOutput && (
        <section aria-labelledby="agent-summary-title">
          <h2 id="agent-summary-title">{t('reports.agentSummary')}</h2>
          <p className={styles.agentSummary}>{manifest.finalOutput}</p>
        </section>
      )}
      {exploring && <Findings runId={manifest.runId} findings={findings} running={manifest.status === 'running'} />}

      {manifest.steps.length > 0 && manifest.status !== 'running' && (
        <section aria-labelledby="verdicts-title">
          <h2 id="verdicts-title">{t('reports.verdicts')}</h2>
          <ol className={styles.verdicts}>
            {manifest.steps.map((step) => (
              <Result key={step.step} marker={step.step} name={step.text} detail={step.reason}
                passed={step.verdict === 'PASS' ? true : step.verdict === 'FAIL' ? false : null} disputed={step.verdict === 'DISPUTED'} />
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
