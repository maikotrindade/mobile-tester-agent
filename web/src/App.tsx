import { useEffect, useRef } from 'react';
import './App.css';
import { BrowserRouter, Link, Routes, Route, useLocation } from 'react-router-dom';
import Home from './pages/home/Home';
import Explore from './pages/explore/Explore';
import Settings from './pages/settings/Settings';
import Reports from './pages/reports/Reports';
import PastReport from './pages/reports/PastReport';
import About from './pages/about/About';
import TopNav from './TopNav';
import { Footer } from './Footer';
import { LanguageProvider } from './i18n/LanguageContext';
import { useLanguage } from './i18n/useLanguage';
import { RunProvider } from './run/RunContext';
import { useRun } from './run/useRun';
import { usePageTitle } from './usePageTitle';
import ui from './ui.module.css';

/** Moves focus to the new page's heading, so screen readers hear where they landed. */
function useRouteFocus() {
  const { pathname } = useLocation();
  const previous = useRef(pathname);
  useEffect(() => {
    if (previous.current === pathname) return;
    previous.current = pathname;
    window.scrollTo(0, 0);
    document.querySelector<HTMLElement>('main h1')?.focus({ preventScroll: true });
  }, [pathname]);
}

/** Announces run changes on every page, wherever the user is when the run ends. */
function RunAnnouncer() {
  const { run, stopping } = useRun();
  const { t } = useLanguage();
  let message = '';
  if (run.phase === 'running') message = stopping ? t('home.stopping') : t('home.runStarted');
  if (run.phase === 'done') message = t(run.message.key, run.message.vars);
  return <p role="status" className={ui.hidden}>{message}</p>;
}

function NotFound() {
  const { t } = useLanguage();
  usePageTitle(t('nav.notFound'));
  return (
    <div className="page">
      <h1 tabIndex={-1}>{t('nav.notFound')}</h1>
      <p>{t('nav.notFoundBody')}</p>
      <Link to="/">{t('nav.notFoundCta')}</Link>
    </div>
  );
}

export function Shell() {
  const { t } = useLanguage();
  useRouteFocus();
  return (
    <>
      <a
        className="skipLink"
        href="#main"
        onClick={(e) => {
          e.preventDefault();
          document.getElementById('main')?.focus();
        }}
      >
        {t('nav.skip')}
      </a>
      <TopNav />
      <main id="main" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/explore" element={<Explore />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="/reports" element={<Reports />} />
          <Route path="/reports/:runId" element={<PastReport />} />
          <Route path="/about" element={<About />} />
          <Route path="*" element={<NotFound />} />
        </Routes>
      </main>
      <Footer />
      <RunAnnouncer />
    </>
  );
}

function App() {
  return (
    <LanguageProvider>
      <RunProvider>
        <BrowserRouter>
          <Shell />
        </BrowserRouter>
      </RunProvider>
    </LanguageProvider>
  );
}

export default App;
