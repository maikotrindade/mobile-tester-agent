import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import type { AppProblem, Finding, Severity } from '../../run/useRun';
import { fileUrl } from './format';

const order: Severity[] = ['BLOCKER', 'MAJOR', 'MINOR', 'COSMETIC'];

/** Crashes and freezes from the system log: facts, whatever the agent concluded. */
export function Problems({ problems }: { problems: AppProblem[] }) {
  const { t } = useLanguage();
  return (
    <section aria-labelledby="problems-title">
      <h2 id="problems-title">{t('reports.problems')}</h2>
      <p className={ui.help}>{t('reports.problemsNote')}</p>
      <ul className={styles.problems}>
        {problems.map((problem) => (
          <li key={problem.id}>
            <Icon name="alert" />
            <span>
              <strong>{t(`problem.${problem.kind}`)}</strong>
              {problem.detail && <> <code>{problem.detail}</code></>}
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** What an exploratory run reported, worst first. */
export function Findings({ runId, findings, running }: { runId: string; findings: Finding[]; running: boolean }) {
  const { t } = useLanguage();
  const sorted = [...findings].sort((a, b) => order.indexOf(a.severity) - order.indexOf(b.severity));
  return (
    <section aria-labelledby="findings-title">
      <h2 id="findings-title">{t('reports.findings', { count: findings.length })}</h2>
      <p className={ui.help}>{t('reports.findingsNote')}</p>
      {findings.length === 0 && <p className={styles.empty}>{t(running ? 'reports.noFindingsYet' : 'reports.noFindings')}</p>}
      <ol className={styles.findings}>
        {sorted.map((finding) => (
          <li key={finding.number}>
            <h3>{finding.title}</h3>
            <p className={styles.severity} data-severity={finding.severity}>{t(`severity.${finding.severity}`)}</p>
            <dl className={styles.findingFacts}>
              <div><dt>{t('reports.screen')}</dt><dd>{finding.screen}</dd></div>
              <div><dt>{t('reports.reproduce')}</dt><dd>{finding.stepsToReproduce}</dd></div>
              <div><dt>{t('reports.actual')}</dt><dd>{finding.actual}</dd></div>
              <div><dt>{t('reports.expected')}</dt><dd>{finding.expected}</dd></div>
              <div><dt>{t('reports.evidence')}</dt><dd>{t(`evidence.${finding.evidence}`)}</dd></div>
            </dl>
            {finding.screenshotPath && (
              <a href={fileUrl(runId, finding.screenshotPath)} target="_blank" rel="noopener noreferrer">
                {t('reports.findingImage')}<span className={ui.hidden}> ({finding.title})</span>
              </a>
            )}
          </li>
        ))}
      </ol>
    </section>
  );
}
