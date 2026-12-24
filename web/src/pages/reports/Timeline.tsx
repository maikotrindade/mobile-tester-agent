import { useState } from 'react';
import styles from './Reports.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import type { ReportManifest } from '../../run/useRun';
import { cleanPrefix, fileUrl, formatTime, isUnsuccessful, tryFormatJson } from './format';

/** Every event in order: time on the left, the stop on the line, what happened on the right. */
export function Timeline({ manifest }: { manifest: ReportManifest }) {
  const { t, language } = useLanguage();
  const [onlyProblems, setOnlyProblems] = useState(false);
  // Screen dumps are long, so they start closed. Everything else starts open.
  const [toggled, setToggled] = useState<Set<number>>(new Set());

  const { events } = manifest;
  const problems = events.filter((e) => isUnsuccessful(e.resultPrefix));
  const visible = onlyProblems ? problems : events;

  const toggle = (index: number) =>
    setToggled((prev) => {
      const next = new Set(prev);
      if (!next.delete(index)) next.add(index);
      return next;
    });

  const empty =
    events.length > 0 ? t('reports.noProblems')
    : !manifest.logsEnabled ? t('reports.logsOff')
    : manifest.status === 'running' ? t('reports.noEventsRunning')
    : t('reports.noEvents');

  return (
    <section aria-labelledby="timeline-title">
      <div className={styles.timelineHead}>
        <h2 id="timeline-title">{t('reports.timeline', { count: events.length })}</h2>
        {events.length > 0 && (
          <label className={styles.filter}>
            <input type="checkbox" checked={onlyProblems} onChange={(e) => setOnlyProblems(e.target.checked)} />
            {t('reports.onlyProblems', { count: problems.length })}
          </label>
        )}
      </div>
      {visible.length === 0 && <p className={styles.empty}>{empty}</p>}
      <ol className={styles.events}>
        {visible.map((event) => {
          const prefix = cleanPrefix(event.resultPrefix);
          const failed = isUnsuccessful(event.resultPrefix);
          const previous = events[events.indexOf(event) - 1];
          const hasBody = !!(event.args || event.result || event.message || event.screenshotPath);
          const startsClosed = event.toolName === 'perceiveScreen';
          const isOpen = hasBody && startsClosed === toggled.has(event.index);
          const bodyId = `event-${event.index}`;
          const name =
            event.type === 'tool' && event.toolName ? <code>{event.toolName}</code>
            : event.type === 'screenshot' ? t('reports.screenshot')
            : event.type === 'crash' ? t('reports.problems')
            : t('reports.log');
          const heading = (
            <>
              <span className={styles.eventName}>{name}</span>
              {prefix && (
                <span className={styles.prefix} data-failed={failed || undefined}>
                  <Icon name={failed ? 'cross' : 'check'} size={14} />{prefix}
                </span>
              )}
            </>
          );
          return (
            <li key={event.index} className={styles.event}>
              <span className={styles.time}>
                <time dateTime={event.timestamp}>{formatTime(event.timestamp, language)}</time>
                <span className={styles.number}><span className={ui.hidden}>{t('reports.event', { index: event.index })}</span><span aria-hidden="true">#{event.index}</span></span>
              </span>
              <span className={styles.dot} data-failed={failed || undefined} aria-hidden="true" />
              <div className={styles.eventContent}>
                {hasBody ? (
                  <button type="button" className={styles.eventHead} aria-expanded={isOpen} aria-controls={isOpen ? bodyId : undefined} onClick={() => toggle(event.index)}>
                    {heading}
                    <span className={styles.chevron}><Icon name="chevron" /></span>
                  </button>
                ) : (
                  <div className={styles.eventHead}>{heading}</div>
                )}
                {isOpen && (
                  <div id={bodyId} className={styles.eventBody}>
                    {event.args && (
                      <div>
                        <p className={styles.bodyLabel}>{t('reports.arguments')}</p>
                        <pre tabIndex={0} role="region" aria-label={`${t('reports.arguments')}, ${t('reports.event', { index: event.index })}`}>{event.args}</pre>
                      </div>
                    )}
                    {event.result && (
                      <div>
                        <p className={styles.bodyLabel}>{t('reports.result')}</p>
                        <pre tabIndex={0} role="region" aria-label={`${t('reports.result')}, ${t('reports.event', { index: event.index })}`}>{tryFormatJson(event.result)}</pre>
                      </div>
                    )}
                    {event.message && <p className={styles.message}>{event.message}</p>}
                    {event.screenshotPath && (
                      <figure className={styles.shot}>
                        <img
                          src={fileUrl(manifest.runId, event.screenshotPath)}
                          loading="lazy"
                          alt={previous?.toolName
                            ? t('reports.screenshotAlt', { tool: previous.toolName, index: event.index })
                            : t('reports.screenshotAltPlain', { index: event.index })}
                        />
                        <figcaption>
                          <a href={fileUrl(manifest.runId, event.screenshotPath)} target="_blank" rel="noopener noreferrer">
                            {t('reports.openImage')}<span className={ui.hidden}> ({t('reports.event', { index: event.index })})</span>
                          </a>
                        </figcaption>
                      </figure>
                    )}
                  </div>
                )}
              </div>
            </li>
          );
        })}
      </ol>
    </section>
  );
}
