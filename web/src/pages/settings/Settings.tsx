import { useRef, useState, type FormEvent, type ReactNode } from 'react';
import styles from './Settings.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { usePageTitle } from '../../usePageTitle';
import type { Message } from '../../run/useRun';

const MODELS = [
  ['Opus47', 'Claude Opus 4.7'],
  ['DeepSeekV4Flash', 'DeepSeek V4 Flash'],
  ['Gemini3Pro', 'Gemini 3 Pro'],
  ['GPT52Pro', 'GPT-5.2 Pro'],
  ['QWEN36B', 'QWEN 3 6B'],
  ['Llama4', 'Llama 4'],
  ['Grok8BExecutor', 'Grok 8B'],
];

const read = (key: string, fallback: string) => localStorage.getItem(key) || fallback;

const loadSettings = () => ({
  executorInfoId: read('executorInfoId', ''),
  llmTemperature: read('llmTemperature', '0.2'),
  maxAgentIterations: read('maxAgentIterations', '50'),
  logsEnabled: read('logsEnabled', 'true') === 'true',
  screenshotsEnabled: read('screenshotsEnabled', 'true') === 'true',
  recordingEnabled: read('recordingEnabled', 'false') === 'true',
  apiBaseUrl: read('apiBaseUrl', 'http://localhost:8080'),
  packageName: read('packageName', ''),
});

type SettingsForm = ReturnType<typeof loadSettings>;
type Errors = Partial<Record<keyof SettingsForm, Message['key']>>;

function validate(form: SettingsForm): Errors {
  const errors: Errors = {};
  const iterations = Number(form.maxAgentIterations);
  if (!form.executorInfoId) errors.executorInfoId = 'settings.errModel';
  if (!Number.isInteger(iterations) || iterations < 1 || iterations > 200) {
    errors.maxAgentIterations = 'settings.errIterations';
  }
  if (!/^https?:\/\/\S+$/.test(form.apiBaseUrl)) errors.apiBaseUrl = 'settings.errUrl';
  return errors;
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <fieldset className={styles.section}>
      <legend>{title}</legend>
      <div className={styles.fields}>{children}</div>
    </fieldset>
  );
}

const Settings = () => {
  const { t } = useLanguage();
  usePageTitle(t('settings.title'));
  const [form, setForm] = useState(loadSettings);
  const [errors, setErrors] = useState<Errors>({});
  const [saving, setSaving] = useState(false);
  const [result, setResult] = useState<{ ok: boolean; message: Message } | null>(null);
  const formRef = useRef<HTMLFormElement>(null);

  const set = <K extends keyof SettingsForm>(key: K, value: SettingsForm[K]) => {
    setForm((prev) => ({ ...prev, [key]: value }));
    setErrors((prev) => ({ ...prev, [key]: undefined }));
    setResult(null);
  };

  const handleSave = async (e: FormEvent) => {
    e.preventDefault();
    if (saving) return;
    const found = validate(form);
    setErrors(found);
    if (Object.keys(found).length > 0) {
      setResult({ ok: false, message: { key: 'settings.errSummary' } });
      const first = Array.from(formRef.current?.elements ?? []).find((el) => (el as HTMLInputElement).name in found);
      (first as HTMLElement | undefined)?.focus();
      return;
    }

    Object.entries(form).forEach(([key, value]) => localStorage.setItem(key, String(value).trim()));

    setSaving(true);
    setResult(null);
    try {
      const response = await fetch('/api/config', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          ...form,
          llmTemperature: Number(form.llmTemperature),
          maxAgentIterations: Number(form.maxAgentIterations),
        }),
      });
      const body = await response.text();
      if (response.ok) setResult({ ok: true, message: { key: 'settings.successSaved' } });
      // The dev proxy answers with an empty 5xx when nothing listens on :8080.
      else if (!body) setResult({ ok: false, message: { key: 'settings.errorSaving' } });
      else setResult({ ok: false, message: { key: 'settings.failedSaved', vars: { message: body } } });
    } catch (error) {
      console.error('Error saving settings:', error);
      setResult({ ok: false, message: { key: 'settings.errorSaving' } });
    } finally {
      setSaving(false);
    }
  };

  /** Shared wiring between a control, its help text and its error. */
  const describe = (name: keyof SettingsForm) => ({
    id: name,
    name,
    'aria-invalid': errors[name] ? true : undefined,
    'aria-describedby': errors[name] ? `${name}-error ${name}-help` : `${name}-help`,
  });
  const notes = (name: keyof SettingsForm, help: string) => (
    <>
      {errors[name] && <p id={`${name}-error`} className={ui.error}><Icon name="alert" />{t(errors[name])}</p>}
      <p id={`${name}-help`} className={ui.help}>{help}</p>
    </>
  );
  const checkbox = (name: 'logsEnabled' | 'screenshotsEnabled' | 'recordingEnabled', label: string, help: string) => (
    <div className={styles.check}>
      <input type="checkbox" {...describe(name)} checked={form[name]} onChange={(e) => set(name, e.target.checked)} />
      <label htmlFor={name}>{label}</label>
      <p id={`${name}-help`} className={ui.help}>{help}</p>
    </div>
  );

  return (
    <form className={styles.page} onSubmit={handleSave} noValidate ref={formRef}>
      <div>
        <h1 tabIndex={-1}>{t('settings.title')}</h1>
        <p className={styles.intro}>{t('settings.intro')}</p>
      </div>

      <Section title={t('settings.appSection')}>
        <div className={ui.field}>
          <label htmlFor="packageName" className={ui.label}>{t('settings.packageNameLabel')}</label>
          <input type="text" className={`${ui.input} ${styles.code}`} {...describe('packageName')} value={form.packageName} placeholder="com.example.myapp" autoCapitalize="none" autoComplete="off" spellCheck={false} onChange={(e) => set('packageName', e.target.value)} />
          {notes('packageName', t('settings.packageNameHelp'))}
        </div>
      </Section>

      <Section title={t('settings.modelSection')}>
        <div className={ui.field}>
          <label htmlFor="executorInfoId" className={ui.label}>{t('settings.selectModelLabel')}</label>
          <select className={ui.input} {...describe('executorInfoId')} aria-describedby={errors.executorInfoId && 'executorInfoId-error'} required value={form.executorInfoId} onChange={(e) => set('executorInfoId', e.target.value)}>
            <option value="">{t('settings.selectModelPlaceholder')}</option>
            {MODELS.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
          {errors.executorInfoId && <p id="executorInfoId-error" className={ui.error}><Icon name="alert" />{t(errors.executorInfoId)}</p>}
        </div>
        <div className={ui.field}>
          <div className={styles.rangeHead}>
            <label htmlFor="llmTemperature" className={ui.label}>{t('settings.llmTemperatureLabel')}</label>
            <output htmlFor="llmTemperature" aria-live="off">{form.llmTemperature}</output>
          </div>
          <input type="range" className={styles.range} {...describe('llmTemperature')} min="0" max="10" step="0.2" value={form.llmTemperature} onChange={(e) => set('llmTemperature', e.target.value)} />
          {notes('llmTemperature', t('settings.llmTemperatureHelp'))}
        </div>
        <div className={ui.field}>
          <label htmlFor="maxAgentIterations" className={ui.label}>{t('settings.maxIterationsLabel')}</label>
          <input type="number" className={`${ui.input} ${styles.short}`} {...describe('maxAgentIterations')} min="1" max="200" required value={form.maxAgentIterations} onChange={(e) => set('maxAgentIterations', e.target.value)} />
          {notes('maxAgentIterations', t('settings.maxIterationsHelp'))}
        </div>
      </Section>

      <Section title={t('settings.evidenceSection')}>
        {checkbox('logsEnabled', t('settings.logsLabel'), t('settings.logsHelp'))}
        {checkbox('screenshotsEnabled', t('settings.screenshotsLabel'), t('settings.screenshotsHelp'))}
        {checkbox('recordingEnabled', t('settings.recordingLabel'), t('settings.recordingHelp'))}
      </Section>

      <Section title={t('settings.connectionSection')}>
        <div className={ui.field}>
          <label htmlFor="apiBaseUrl" className={ui.label}>{t('settings.apiBaseUrlLabel')}</label>
          <input type="url" className={`${ui.input} ${styles.code}`} {...describe('apiBaseUrl')} required value={form.apiBaseUrl} placeholder="http://localhost:8080" onChange={(e) => set('apiBaseUrl', e.target.value)} />
          {notes('apiBaseUrl', t('settings.apiBaseUrlHelp'))}
        </div>
      </Section>

      <div className={styles.actions}>
        <button type="submit" className={`${ui.button} ${ui.primary}`} aria-disabled={saving || undefined}>
          {saving ? t('settings.saving') : t('settings.saveSettings')}
        </button>
        <div role="status">
          {result && (
            <p className={result.ok ? styles.success : ui.error}>
              <Icon name={result.ok ? 'check' : 'alert'} />{t(result.message.key, result.message.vars)}
            </p>
          )}
        </div>
      </div>
    </form>
  );
};

export default Settings;
