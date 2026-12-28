import { useRef, useState } from 'react';
import styles from './Explore.module.css';
import home from '../home/Home.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { DeviceField } from '../../run/DeviceField';
import { PersonaField } from '../../run/PersonaField';
import { EXPLORATION, useRun } from '../../run/useRun';
import { useDevice } from '../../run/useDevice';
import { usePersona } from '../../run/usePersona';
import { usePageTitle } from '../../usePageTitle';
import { RunBoard } from '../home/RunBoard';

const MIN_ACTIONS = 5;
const MAX_ACTIONS = 100;

/** A run without steps: the agent looks around and reports what it finds wrong. */
function Explore() {
  const { t } = useLanguage();
  usePageTitle(t('explore.title'));
  const { start } = useRun();
  const personas = usePersona();
  const device = useDevice();
  const { persona } = personas;

  const [goal, setGoal] = useState(() => localStorage.getItem('exploreGoal') ?? '');
  const [actions, setActions] = useState('30');
  const [errors, setErrors] = useState({ goal: false, actions: false, app: false });
  const [packageName] = useState(() => localStorage.getItem('packageName')?.trim() ?? '');
  const goalRef = useRef<HTMLTextAreaElement>(null);
  const actionsRef = useRef<HTMLInputElement>(null);

  const handleRun = () => {
    const maxActions = Number(actions);
    const wrong = {
      goal: !goal.trim() && !persona,
      actions: !Number.isInteger(maxActions) || maxActions < MIN_ACTIONS || maxActions > MAX_ACTIONS,
      app: !packageName,
    };
    setErrors(wrong);
    if (wrong.goal) return goalRef.current?.focus();
    if (wrong.actions) return actionsRef.current?.focus();
    if (wrong.app) return;
    void start({
      scenarioId: EXPLORATION,
      goal: goal.trim() || persona!.goal,
      packageName,
      steps: [],
      persona: persona?.id,
      deviceSerial: device.serial,
      maxActions,
    });
  };

  return (
    <div className="page">
      <h1 tabIndex={-1}>{t('explore.title')}</h1>
      <p className={ui.help}>{t('explore.intro')}</p>
      <div className={home.sheet} style={{ width: '100%' }}>
        <div className={`${home.document} ${styles.fields}`}>
          <PersonaField {...personas} />
          <DeviceField {...device} />

          <div className={ui.field}>
            <label htmlFor="explore-goal" className={ui.label}>{t('explore.goal')}</label>
            {errors.goal && <p id="explore-goal-error" className={ui.error}><Icon name="alert" />{t('explore.errGoal')}</p>}
            <textarea
              id="explore-goal"
              ref={goalRef}
              className={`${ui.input} ${styles.goal}`}
              value={goal}
              aria-invalid={errors.goal || undefined}
              aria-describedby={errors.goal ? 'explore-goal-error explore-goal-help' : 'explore-goal-help'}
              onChange={(e) => {
                setGoal(e.target.value);
                localStorage.setItem('exploreGoal', e.target.value);
                setErrors((prev) => ({ ...prev, goal: false }));
              }}
            />
            <p id="explore-goal-help" className={ui.help}>
              {persona
                ? <>{t('explore.goalFromPersona', { name: persona.name })} <span lang="en">{persona.goal}</span></>
                : t('explore.goalHelp')}
            </p>
          </div>

          <div className={ui.field}>
            <label htmlFor="explore-actions" className={ui.label}>{t('explore.actions')}</label>
            {errors.actions && (
              <p id="explore-actions-error" className={ui.error}>
                <Icon name="alert" />{t('explore.errActions', { min: MIN_ACTIONS, max: MAX_ACTIONS })}
              </p>
            )}
            <input
              id="explore-actions"
              ref={actionsRef}
              type="number"
              min={MIN_ACTIONS}
              max={MAX_ACTIONS}
              className={`${ui.input} ${styles.actions}`}
              value={actions}
              aria-invalid={errors.actions || undefined}
              aria-describedby={errors.actions ? 'explore-actions-error explore-actions-help' : 'explore-actions-help'}
              onChange={(e) => {
                setActions(e.target.value);
                setErrors((prev) => ({ ...prev, actions: false }));
              }}
            />
            <p id="explore-actions-help" className={ui.help}>{t('explore.actionsHelp')}</p>
          </div>
        </div>
        <RunBoard
          scenarioId={EXPLORATION}
          packageName={packageName}
          missingApp={errors.app}
          edited={false}
          runLabel={t('explore.run')}
          onRun={handleRun}
        />
      </div>
    </div>
  );
}

export default Explore;
