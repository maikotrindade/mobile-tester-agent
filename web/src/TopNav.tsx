import { Link, NavLink } from 'react-router-dom';
import styles from './TopNav.module.css';
import ui from './ui.module.css';
import { Icon, type IconName } from './Icon';
import { useTheme } from './useTheme';
import { useLanguage } from './i18n/useLanguage';
import { reportStatus } from './run/reportStatus';
import { useRun } from './run/useRun';

type LastRun = 'running' | 'completed' | 'passed' | 'healed' | 'failed' | 'stopped';

const statusIcon: Record<Exclude<LastRun, 'running'>, IconName> = {
  completed: 'dot',
  passed: 'check',
  healed: 'alert',
  failed: 'cross',
  stopped: 'stop',
};

function useLastRun(): LastRun | null {
  const { run, report } = useRun();
  if (run.phase === 'running') return 'running';
  if (run.phase === 'done' && (run.outcome === 'passed' || run.outcome === 'failed')) return run.outcome;
  return report.state === 'ready' ? reportStatus(report.manifest) : null;
}

const TopNav = () => {
  const { theme, toggleTheme } = useTheme();
  const { language, toggleLanguage, t } = useLanguage();
  const lastRun = useLastRun();

  const themeLabel = theme === 'dark' ? t('topnav.toLight') : t('topnav.toDark');
  const langLabel = language === 'en' ? t('topnav.toFrench') : t('topnav.toEnglish');
  const otherLanguage = language === 'en' ? 'fr' : 'en';

  return (
    <header className={styles.band}>
      <div className={styles.content}>
        <Link to="/" className={styles.brand}>
          <span className={styles.mark}>
            <img src="/robot.png" alt="" width="24" height="24" />
          </span>
          Mobile Tester
        </Link>

        <nav aria-label={t('nav.label')} className={styles.nav}>
          <ul className={styles.links}>
            <li><NavLink to="/" className={styles.link}>{t('nav.home')}</NavLink></li>
            <li><NavLink to="/explore" className={styles.link}>{t('nav.explore')}</NavLink></li>
            <li>
              <NavLink to="/reports" className={styles.link}>
                {t('nav.reports')}
                {lastRun && (
                  <>
                    {lastRun === 'running'
                      ? <span className={styles.pulse} aria-hidden="true" />
                      : <Icon name={statusIcon[lastRun]} size={14} />}
                    <span className={ui.hidden}>
                      {' '}({t('status.last', { status: t(`status.${lastRun}`) })})
                    </span>
                  </>
                )}
              </NavLink>
            </li>
            <li><NavLink to="/settings" className={styles.link}>{t('nav.settings')}</NavLink></li>
            <li><NavLink to="/about" className={styles.link}>{t('nav.about')}</NavLink></li>
          </ul>
        </nav>

        <div className={styles.actions}>
          <button type="button" className={styles.action} onClick={toggleLanguage} lang={otherLanguage} aria-label={`${otherLanguage.toUpperCase()}: ${langLabel}`} title={langLabel}>
            {otherLanguage.toUpperCase()}
          </button>
          <button type="button" className={styles.action} onClick={toggleTheme} aria-label={themeLabel} title={themeLabel}>
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} size={20} />
          </button>
        </div>
      </div>
    </header>
  );
};

export default TopNav;
