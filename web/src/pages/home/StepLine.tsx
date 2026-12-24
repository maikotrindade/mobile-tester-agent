import { useRef, useState, type KeyboardEvent, type RefObject } from 'react';
import styles from './Home.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import type { Verdict } from '../../run/verdicts';
import type { Step } from './scenarios';

interface Props {
  steps: Step[];
  onChange: (steps: Step[]) => void;
  verdictFor: (index: number, step: Step) => Verdict | undefined;
  running: boolean;
  newStep: string;
  onNewStep: (value: string) => void;
  onAdd: () => void;
  newStepRef: RefObject<HTMLInputElement | null>;
  error: boolean;
  announce: (message: string) => void;
}

const isPlainEnter = (e: KeyboardEvent) => e.key === 'Enter' && !e.nativeEvent.isComposing;

export function StepLine({ steps, onChange, verdictFor, running, newStep, onNewStep, onAdd, newStepRef, error, announce }: Props) {
  const { t } = useLanguage();
  const beforeEdit = useRef('');
  const [emptied, setEmptied] = useState<number | null>(null);

  const setText = (id: number, description: string) =>
    onChange(steps.map((step) => (step.id === id ? { ...step, description } : step)));

  const move = (from: number, to: number) => {
    if (to < 0 || to >= steps.length) return;
    const next = [...steps];
    next.splice(to, 0, ...next.splice(from, 1));
    onChange(next);
    announce(t('home.stepMoved', { number: to + 1 }));
  };

  const remove = (id: number, number: number) => {
    onChange(steps.filter((step) => step.id !== id));
    announce(t('home.stepRemoved', { number }));
    newStepRef.current?.focus();
  };

  return (
    <div className={styles.line} data-running={running || undefined}>
      <ol className={styles.stops}>
        {steps.map((step, index) => {
          const number = index + 1;
          const verdict = verdictFor(index, step);
          const text = emptied === step.id ? '' : step.description;
          return (
            <li key={step.id} className={styles.stop}>
              <span
                className={styles.marker}
                data-verdict={verdict && (verdict.passed ? 'passed' : 'failed')}
                aria-hidden="true"
              >
                {number}
              </span>
              <div className={styles.stopBody}>
                <div className={styles.grow} data-value={text}>
                  <textarea
                    className={styles.stepText}
                    rows={1}
                    value={text}
                    aria-label={t('home.stepLabel', { number })}
                    aria-describedby={verdict ? `verdict-${step.id}` : undefined}
                    onFocus={() => { beforeEdit.current = step.description; }}
                    onChange={(e) => {
                      const value = e.target.value.replace(/\n/g, ' ');
                      // An empty step is never saved: it reverts on blur, or is removed on purpose.
                      setEmptied(value.trim() ? null : step.id);
                      if (value.trim()) setText(step.id, value);
                    }}
                    onBlur={() => {
                      if (emptied !== step.id) return;
                      setEmptied(null);
                      setText(step.id, beforeEdit.current);
                    }}
                    onKeyDown={(e) => {
                      if (!isPlainEnter(e)) return;
                      e.preventDefault();
                      newStepRef.current?.focus();
                    }}
                  />
                </div>
                {verdict && (
                  <p id={`verdict-${step.id}`} className={styles.verdict} data-verdict={verdict.passed ? 'passed' : 'failed'}>
                    <Icon name={verdict.passed ? 'check' : 'cross'} size={16} />
                    <span>
                      <strong>{verdict.passed ? t('home.stepPassed') : t('home.stepFailed')}</strong>
                      {verdict.reason && ` · ${verdict.reason}`}
                    </span>
                  </p>
                )}
              </div>
              <div className={styles.stopActions}>
                {/* aria-disabled keeps focus on the button when a step reaches either end. */}
                <button type="button" className={ui.iconButton} aria-label={t('home.moveUp', { number })} title={t('home.moveUp', { number })} aria-disabled={index === 0} onClick={() => move(index, index - 1)}>
                  <Icon name="up" />
                </button>
                <button type="button" className={ui.iconButton} aria-label={t('home.moveDown', { number })} title={t('home.moveDown', { number })} aria-disabled={index === steps.length - 1} onClick={() => move(index, index + 1)}>
                  <Icon name="down" />
                </button>
                <button type="button" className={ui.iconButton} aria-label={t('home.removeStep', { number })} title={t('home.removeStep', { number })} onClick={() => remove(step.id, number)}>
                  <Icon name="trash" />
                </button>
              </div>
            </li>
          );
        })}
      </ol>
      <div className={`${styles.stop} ${styles.stopNext}`}>
        <span className={`${styles.marker} ${styles.markerNext}`} aria-hidden="true"><Icon name="plus" size={16} /></span>
        <div className={ui.field}>
          <label className={ui.label} htmlFor="new-step">{t('home.addStepLabel')}</label>
          <div className={styles.addRow}>
            <input
              id="new-step"
              ref={newStepRef}
              type="text"
              className={ui.input}
              placeholder={t('home.stepPlaceholder')}
              value={newStep}
              aria-invalid={error || undefined}
              aria-describedby={error ? 'new-step-error new-step-hint' : 'new-step-hint'}
              onChange={(e) => onNewStep(e.target.value)}
              onKeyDown={(e) => {
                if (!isPlainEnter(e)) return;
                e.preventDefault();
                onAdd();
              }}
            />
            <button type="button" className={ui.button} onClick={onAdd}>{t('home.addStep')}</button>
          </div>
          {error && <p id="new-step-error" className={ui.error}><Icon name="alert" />{t('home.errSteps')}</p>}
          <p id="new-step-hint" className={ui.help}>{t('home.stepHint')}</p>
        </div>
      </div>
    </div>
  );
}
