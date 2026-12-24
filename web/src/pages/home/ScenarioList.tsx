import { useRef, useState } from 'react';
import styles from './Home.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import type { Scenario } from './scenarios';

interface Props {
  scenarios: Scenario[];
  currentId?: string;
  onOpen: (scenario: Scenario) => void;
  onDelete: (id: string) => void;
}

export function ScenarioList({ scenarios, currentId, onOpen, onDelete }: Props) {
  const { t, language } = useLanguage();
  const [confirming, setConfirming] = useState<string | null>(null);
  const deleteButtons = useRef(new Map<string, HTMLButtonElement>());

  const cancel = (id: string) => {
    setConfirming(null);
    // The delete button is back in the page after this render.
    window.setTimeout(() => deleteButtons.current.get(id)?.focus());
  };

  return (
    <ul className={styles.index}>
      {scenarios.map((scenario) => {
        const name = scenario.goal || t('home.untitled');
        if (confirming === scenario.id) {
          return (
            <li key={scenario.id} className={styles.confirm}>
              <div
                role="group"
                aria-labelledby="confirm-delete"
                onKeyDown={(e) => e.key === 'Escape' && cancel(scenario.id)}
              >
                <p id="confirm-delete"><strong>{name}</strong><br />{t('home.confirmDelete')}</p>
                <div className={styles.confirmActions}>
                  <button
                    type="button"
                    className={`${ui.button} ${ui.danger}`}
                    onClick={() => {
                      setConfirming(null);
                      onDelete(scenario.id);
                    }}
                  >
                    {t('home.delete')}
                  </button>
                  <button type="button" className={ui.button} autoFocus aria-describedby="confirm-delete" onClick={() => cancel(scenario.id)}>
                    {t('home.keep')}
                  </button>
                </div>
              </div>
            </li>
          );
        }
        const count = scenario.steps.length;
        return (
          <li key={scenario.id} className={styles.row} data-current={scenario.id === currentId || undefined}>
            <button
              type="button"
              className={styles.open}
              aria-current={scenario.id === currentId ? 'true' : undefined}
              onClick={() => onOpen(scenario)}
            >
              <span className={styles.rowName}>{name}</span>
              <span className={styles.rowMeta}>
                {count === 1 ? t('home.stepsCountOne') : t('home.stepsCount', { count })}
                {' · '}
                {t('home.updated', { date: scenario.updatedAt.toLocaleDateString(language) })}
              </span>
            </button>
            <button
              type="button"
              ref={(node) => {
                if (node) deleteButtons.current.set(scenario.id, node);
                else deleteButtons.current.delete(scenario.id);
              }}
              className={`${ui.iconButton} ${styles.rowDelete}`}
              aria-label={t('home.deleteScenario', { name })}
              title={t('home.delete')}
              onClick={() => setConfirming(scenario.id)}
            >
              <Icon name="trash" />
            </button>
          </li>
        );
      })}
    </ul>
  );
}
