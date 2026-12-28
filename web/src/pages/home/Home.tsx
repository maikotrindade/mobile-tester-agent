import { useEffect, useRef, useState } from 'react';
import styles from './Home.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { DeviceField } from '../../run/DeviceField';
import { PersonaField } from '../../run/PersonaField';
import { useDevice } from '../../run/useDevice';
import { usePersona } from '../../run/usePersona';
import { useRun } from '../../run/useRun';
import { usePageTitle } from '../../usePageTitle';
import { deleteScenario, watchScenarios, type Scenario, type Step } from './scenarios';
import { useDraft } from './useDraft';
import { ScenarioList } from './ScenarioList';
import { StepLine } from './StepLine';
import { RunBoard } from './RunBoard';

// Kept with the open scenario, so leaving the page does not lose a half-typed step.
let typedStep = '';

type ListState = { state: 'loading' } | { state: 'error' } | { state: 'ready'; scenarios: Scenario[] };

function Home() {
  const { t } = useLanguage();
  usePageTitle(t('home.title'));
  const { run, start } = useRun();
  const personas = usePersona();
  const device = useDevice();
  const { draft, saveState, failed, retry, edit, flush, create, open, discard } = useDraft();

  const [list, setList] = useState<ListState>({ state: 'loading' });
  const [newStep, setNewStepState] = useState(typedStep);
  const [errors, setErrors] = useState({ goal: false, steps: false, app: false });
  const [deleteFailed, setDeleteFailed] = useState(false);
  const [notice, setNotice] = useState('');
  const [packageName] = useState(() => localStorage.getItem('packageName')?.trim() ?? '');

  const goalRef = useRef<HTMLTextAreaElement>(null);
  const newStepRef = useRef<HTMLInputElement>(null);
  const editorRef = useRef<HTMLElement>(null);
  const titleRef = useRef<HTMLHeadingElement>(null);

  useEffect(
    () => watchScenarios(
      (scenarios) => setList({ state: 'ready', scenarios }),
      () => setList({ state: 'error' }),
    ),
    [],
  );

  const setNewStep = (value: string) => {
    typedStep = value;
    setNewStepState(value);
  };

  /** Repeating a message still changes the live region, so it is read again. */
  const announce = (message: string) => setNotice((prev) => (prev === message ? `${message}\u00a0` : message));

  const resetForm = () => {
    setNewStep('');
    setErrors({ goal: false, steps: false, app: false });
  };

  const handleNew = () => {
    addStep();
    create();
    resetForm();
    window.setTimeout(() => goalRef.current?.focus());
  };

  const handleOpen = (scenario: Scenario) => {
    if (scenario.id !== draft?.id) {
      addStep();
      open(scenario);
      resetForm();
    }
    window.setTimeout(() => editorRef.current?.focus());
  };

  const handleDelete = async (id: string) => {
    titleRef.current?.focus();
    setDeleteFailed(false);
    try {
      await deleteScenario(id);
      if (draft?.id === id) setNewStep('');
      discard(id);
      announce(t('home.scenarioRemoved'));
    } catch (err) {
      console.error('Failed to delete scenario:', err);
      setDeleteFailed(true);
    }
  };

  const steps = draft?.steps ?? [];

  /** Adds the typed step, if any, and returns the resulting list. */
  const addStep = (): Step[] => {
    const description = newStep.trim();
    if (!description) return steps;
    const next = [...steps, { id: Math.max(0, ...steps.map((s) => s.id)) + 1, description }];
    edit({ steps: next });
    setNewStep('');
    announce(t('home.stepAdded', { number: next.length }));
    setErrors((prev) => ({ ...prev, steps: false }));
    return next;
  };

  const handleRun = () => {
    if (!draft) return;
    const allSteps = addStep();
    const missing = { goal: !draft.goal.trim(), steps: allSteps.length === 0, app: !packageName };
    setErrors(missing);
    if (missing.goal) return goalRef.current?.focus();
    if (missing.steps) return newStepRef.current?.focus();
    if (missing.app) return;
    void flush();
    void start({
      scenarioId: draft.id,
      goal: draft.goal,
      packageName,
      steps: allSteps.map((s) => s.description),
      persona: personas.persona?.id,
      deviceSerial: device.serial,
    });
  };

  // A verdict belongs to the text that ran. Editing or moving the step retires it.
  const verdictFor = (index: number, step: Step) =>
    run.phase === 'done' && run.request.scenarioId === draft?.id && run.request.steps[index] === step.description
      ? run.verdicts.get(index + 1)
      : undefined;

  const edited =
    run.phase === 'done' && !!draft &&
    (run.request.goal !== draft.goal ||
      run.request.steps.length !== steps.length ||
      steps.some((step, i) => step.description !== run.request.steps[i]));

  const saveError = failed && (
    <p className={ui.error}>
      <Icon name="alert" />
      <span>
        {failed.id === draft?.id ? t('home.errAutoSave') : t('home.errSaveOther', { name: failed.goal || t('home.untitled') })}{' '}
        <button type="button" className={styles.retry} onClick={retry}>{t('home.retrySave')}</button>
      </span>
    </p>
  );

  return (
    <div className={styles.layout}>
      <section className={styles.sidebar} aria-labelledby="scenarios-title">
        <h1 id="scenarios-title" ref={titleRef} tabIndex={-1}>{t('home.title')}</h1>
        <button type="button" className={`${ui.button} ${ui.primary}`} onClick={handleNew}>
          <Icon name="plus" />{t('home.newScenario')}
        </button>
        <div role="alert">
          {failed?.id !== draft?.id && saveError}
          {deleteFailed && <p className={ui.error}><Icon name="alert" />{t('home.errDelete')}</p>}
          {list.state === 'error' && <p className={ui.error}><Icon name="alert" />{t('home.errLoad')}</p>}
        </div>
        {list.state === 'loading' && <p className={ui.help}>{t('home.loadingScenarios')}</p>}
        {list.state === 'ready' && (
          <div>
            <h2 className={styles.indexTitle}>{t('home.savedScenarios', { count: list.scenarios.length })}</h2>
            {list.scenarios.length === 0
              ? <p className={ui.help}>{t('home.noScenarios')}</p>
              : <ScenarioList scenarios={list.scenarios} currentId={draft?.id} onOpen={handleOpen} onDelete={handleDelete} />}
          </div>
        )}
      </section>

      {draft ? (
        <section className={styles.sheet} ref={editorRef} tabIndex={-1} aria-label={`${t('home.editor')}: ${draft.goal || t('home.untitled')}`}>
          <div className={styles.document}>
            <div className={styles.goalHead}>
              <label htmlFor="test-goal" className={ui.label}>{t('home.testGoalLabel')}</label>
              {saveState !== 'idle' && saveState !== 'error' && (
                <span className={styles.saveState}>{t(`home.${saveState}`)}</span>
              )}
            </div>
            <div role="alert">
              {failed?.id === draft.id && saveError}
            </div>
            <div className={`${styles.grow} ${styles.goalGrow}`} data-value={draft.goal || t('home.testGoalPlaceholder')}>
              <textarea
                id="test-goal"
                ref={goalRef}
                className={styles.goal}
                rows={1}
                placeholder={t('home.testGoalPlaceholder')}
                value={draft.goal}
                aria-invalid={errors.goal || undefined}
                aria-describedby={errors.goal ? 'goal-error' : undefined}
                onChange={(e) => {
                  edit({ goal: e.target.value });
                  setErrors((prev) => ({ ...prev, goal: false }));
                }}
              />
            </div>
            {errors.goal && <p id="goal-error" className={ui.error}><Icon name="alert" />{t('home.errGoal')}</p>}

            <h2 className={styles.stepsTitle}>{t('home.testSteps')}</h2>
            <StepLine
              steps={steps}
              onChange={(next) => edit({ steps: next })}
              verdictFor={verdictFor}
              running={run.phase === 'running' && run.request.scenarioId === draft.id}
              newStep={newStep}
              onNewStep={setNewStep}
              onAdd={addStep}
              newStepRef={newStepRef}
              error={errors.steps}
              announce={announce}
            />
            <div className={styles.persona}>
              <PersonaField {...personas} />
              <DeviceField {...device} />
            </div>
          </div>
          <RunBoard scenarioId={draft.id} packageName={packageName} missingApp={errors.app} edited={edited} onRun={handleRun} />
        </section>
      ) : (
        <section className={`${styles.sheet} ${styles.document}`} aria-labelledby="welcome-title">
          <h2 id="welcome-title" className={styles.welcomeTitle}>{t('home.welcomeTitle')}</h2>
          <p className={styles.prose}>{t('home.welcomeBody')}</p>
          <p className={styles.exampleLabel}>{t('home.welcomeExample')}</p>
          <p className={styles.exampleGoal}>{t('home.exampleGoal')}</p>
          <div className={styles.line}>
            <ol className={styles.stops}>
              {([t('home.exampleStep1'), t('home.exampleStep2'), t('home.exampleStep3')]).map((text, i) => (
                <li key={i} className={styles.stop}>
                  <span className={styles.marker} aria-hidden="true">{i + 1}</span>
                  <p className={styles.exampleStep}>{text}</p>
                </li>
              ))}
            </ol>
          </div>
          <button type="button" className={`${ui.button} ${ui.signal}`} onClick={handleNew}>{t('home.welcomeCta')}</button>
        </section>
      )}
      <p role="status" className={ui.hidden}>{notice}</p>
    </div>
  );
}

export default Home;
