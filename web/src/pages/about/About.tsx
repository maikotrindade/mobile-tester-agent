import styles from './About.module.css';
import ui from '../../ui.module.css';
import { useLanguage } from '../../i18n/useLanguage';
import { usePageTitle } from '../../usePageTitle';

const About = () => {
  const { t } = useLanguage();
  usePageTitle(t('about.title'));

  const flow = [
    { name: t('about.flowDashboard'), description: t('about.flowDashboardDesc') },
    { name: t('about.flowApi'), description: t('about.flowApiDesc') },
    {
      name: t('about.flowAgent'),
      description: t('about.flowAgentDesc'),
      branches: [
        { name: t('about.flowLlm'), description: t('about.flowLlmDesc') },
        { name: t('about.flowTools'), description: t('about.flowToolsDesc') },
      ],
    },
    { name: t('about.flowReport'), description: t('about.flowReportDesc') },
  ];

  return (
    <div className={styles.page}>
      <div>
        <h1 tabIndex={-1}>{t('about.title')}</h1>
        <p className={styles.lead}>
          {t('about.lead1')}<strong>{t('about.leadProduct')}</strong>{t('about.lead2')}
          <strong>{t('about.leadAi')}</strong>{t('about.lead3')}
        </p>
      </div>

      <section aria-labelledby="architecture-title" className={styles.architecture}>
        <h2 id="architecture-title">{t('about.architecture')}</h2>
        <p className={styles.intro}>{t('about.flowIntro')}</p>
        <ol className={styles.flow}>
          {flow.map((stop) => (
            <li key={stop.name}>
              <h3>{stop.name}</h3>
              <p>{stop.description}</p>
              {stop.branches && (
                <ul className={styles.branches}>
                  {stop.branches.map((branch) => (
                    <li key={branch.name}>
                      <h4>{branch.name}</h4>
                      <p>{branch.description}</p>
                    </li>
                  ))}
                </ul>
              )}
            </li>
          ))}
        </ol>
      </section>

      <div className={styles.columns}>
        <section aria-labelledby="backend-title">
          <h2 id="backend-title">{t('about.backendTitle')}</h2>
          <p>
            {t('about.backendP1Pre')}<code>Koog</code>{t('about.backendP1Mid')}
            <code>Ktor</code>{t('about.backendP1Post')}
          </p>
          <p>{t('about.backendP2')}</p>
          <p>{t('about.backendP3')}</p>
          <a className={ui.button} href="https://github.com/maikotrindade/mobile-tester-agent">{t('about.viewRepo')}</a>
        </section>

        <section aria-labelledby="platforms-title">
          <h2 id="platforms-title">{t('about.platformsTitle')}</h2>
          <p>{t('about.platformsIntro')}</p>
          <dl className={styles.platforms}>
            <div><dt>{t('about.platformAndroid')}</dt><dd>{t('about.platformAndroidDesc')}</dd></div>
            <div><dt>{t('about.platformIos')}</dt><dd>{t('about.platformIosDesc')}</dd></div>
            <div><dt>{t('about.platformRn')}</dt><dd>{t('about.platformRnDesc')}</dd></div>
          </dl>
        </section>
      </div>
    </div>
  );
};

export default About;
