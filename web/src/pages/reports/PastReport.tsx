import { useEffect, useState } from 'react';
import axios from 'axios';
import { Link, useParams } from 'react-router-dom';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import type { ReportManifest } from '../../run/useRun';
import { usePageTitle } from '../../usePageTitle';
import { ReportBody } from './ReportBody';
import { RunHistory } from './RunHistory';

type Loaded = { id: string; manifest: ReportManifest } | { id: string; error: 'missing' | 'unreachable' };

/** The report of one run from the history. */
const PastReport = () => {
  const { t } = useLanguage();
  const { runId = '' } = useParams();
  usePageTitle(t('reports.pastTitle'));
  const [loaded, setLoaded] = useState<Loaded | null>(null);

  useEffect(() => {
    let cancelled = false;
    axios.get<ReportManifest>(`/api/runs/${encodeURIComponent(runId)}`)
      .then(({ data }) => { if (!cancelled) setLoaded({ id: runId, manifest: data }); })
      .catch((err) => {
        const missing = axios.isAxiosError(err) && err.response?.status === 404;
        if (!cancelled) setLoaded({ id: runId, error: missing ? 'missing' : 'unreachable' });
      });
    return () => { cancelled = true; };
  }, [runId]);

  const current = loaded?.id === runId ? loaded : null;

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1 tabIndex={-1}>{t('reports.pastTitle')}</h1>
        <div role="status">
          {!current && <p>{t('reports.loading')}</p>}
          {current && 'error' in current && (
            <p className={ui.error}>
              <Icon name="alert" />{t(current.error === 'missing' ? 'reports.pastMissing' : 'reports.loadFailed')}
            </p>
          )}
        </div>
        <Link to="/reports" className={ui.button}>{t('reports.toLatest')}</Link>
      </div>
      {current && 'manifest' in current && <ReportBody manifest={current.manifest} />}
      <RunHistory currentId={runId} refreshKey={runId} />
    </div>
  );
};

export default PastReport;
