import { useState } from 'react';
import { Link } from 'react-router-dom';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { useRun } from '../../run/useRun';
import { usePageTitle } from '../../usePageTitle';
import { ReportBody } from './ReportBody';
import { RunHistory } from './RunHistory';

const Reports = () => {
  const { t } = useLanguage();
  usePageTitle(t('reports.title'));
  const { run, report, detachedRun, stopping, stopError, stop, refreshReport } = useRun();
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
      {report.state === 'ready' && (
        <>
          <ReportBody manifest={report.manifest}>
            {(run.phase === 'running' || detachedRun) && (
              <button type="button" className={ui.button} aria-disabled={stopping || undefined} onClick={() => { if (!stopping) void stop(); }}>
                <Icon name="stop" />{stopping ? t('home.stopping') : t('home.stopTest')}
              </button>
            )}
            <div role="alert">
              {stopError && <p className={ui.error}><Icon name="alert" />{t(stopError.key, stopError.vars)}</p>}
            </div>
          </ReportBody>
          <RunHistory currentId={report.manifest.runId} refreshKey={`${report.manifest.runId} ${report.manifest.status}`} />
        </>
      )}
    </div>
  );
};

export default Reports;
