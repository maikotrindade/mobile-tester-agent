import { useRef, useState, type FormEvent, type ReactNode } from 'react';
import styles from './Settings.module.css';
import ui from '../../ui.module.css';
import { Icon } from '../../Icon';
import { useLanguage } from '../../i18n/useLanguage';
import { usePageTitle } from '../../usePageTitle';
import type { Message } from '../../run/useRun';
import { useModels } from './useModels';

/** Select value for a model that is not in the list. */
const CUSTOM = 'custom';

const read = (key: string, fallback: string) => localStorage.getItem(key) || fallback;

const loadSettings = () => ({
  executorInfoId: read('executorInfoId', ''),
  verdictExecutorInfoId: read('verdictExecutorInfoId', ''),
  // Older versions allowed values that no provider accepts.
  llmTemperature: String(Math.min(1, Number(read('llmTemperature', '0.2')))),
  maxAgentIterations: read('maxAgentIterations', '50'),
  maxOutputTokens: read('maxOutputTokens', ''),
  llmMaxAttempts: read('llmMaxAttempts', '3'),
  parallelToolCalls: read('parallelToolCalls', 'false') === 'true',
  compressHistory: read('compressHistory', 'true') === 'true',
  compressionThreshold: read('compressionThreshold', '8000'),
  logsEnabled: read('logsEnabled', 'true') === 'true',
  screenshotsEnabled: read('screenshotsEnabled', 'true') === 'true',
  recordingEnabled: read('recordingEnabled', 'false') === 'true',
  apiBaseUrl: read('apiBaseUrl', 'http://localhost:8080'),
  packageName: read('packageName', ''),
});

type SettingsForm = ReturnType<typeof loadSettings>;
type Toggle = { [K in keyof SettingsForm]: SettingsForm[K] extends boolean ? K : never }[keyof SettingsForm];
type Errors = Partial<Record<keyof SettingsForm, Message['key']>>;

function validate(form: SettingsForm): Errors {
  const errors: Errors = {};
  const whole = (value: string, min: number, max = Infinity) =>
    value.trim() !== '' && Number.isInteger(Number(value)) && Number(value) >= min && Number(value) <= max;
  if (!form.executorInfoId.trim()) errors.executorInfoId = 'settings.errModel';
  if (!whole(form.maxAgentIterations, 1, 200)) errors.maxAgentIterations = 'settings.errIterations';
  if (form.maxOutputTokens.trim() && !whole(form.maxOutputTokens, 256)) errors.maxOutputTokens = 'settings.errOutputTokens';
  if (!whole(form.llmMaxAttempts, 1, 10)) errors.llmMaxAttempts = 'settings.errAttempts';
  if (form.compressHistory && !whole(form.compressionThreshold, 2000)) {
    errors.compressionThreshold = 'settings.errCompression';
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
  const { catalog, failed: modelsFailed, reload } = useModels();
  const [customModel, setCustomModel] = useState(false);
  // Kept out of `form` so that it is never written to localStorage.
  const [apiKey, setApiKey] = useState('');

  const modelId = catalog?.aliases[form.executorInfoId] ?? form.executorInfoId;
  const provider = catalog?.providers.find((p) => p.id === modelId.split(':')[0]);
  const model = provider?.models.find((m) => m.id === modelId);
  const isCustom = customModel || (catalog !== null && modelId !== '' && !model);
  const temperatureOff = model?.supportsTemperature === false;
  const compressionOff = model?.supportsCompression === false;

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
      if (provider?.keyEnv && apiKey.trim()) {
        const keyResponse = await fetch('/api/api-keys', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ provider: provider.id, apiKey }),
        });
        if (!keyResponse.ok) {
          const message = await keyResponse.text();
          setResult({ ok: false, message: message ? { key: 'settings.failedSaved', vars: { message } } : { key: 'settings.errorSaving' } });
          return;
        }
        setApiKey('');
        void reload();
      }
      const response = await fetch('/api/config', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          ...form,
          executorInfoId: modelId.trim(),
          verdictExecutorInfoId: form.verdictExecutorInfoId || null,
          llmTemperature: Number(form.llmTemperature),
          maxAgentIterations: Number(form.maxAgentIterations),
          maxOutputTokens: form.maxOutputTokens.trim() ? Number(form.maxOutputTokens) : null,
          llmMaxAttempts: Number(form.llmMaxAttempts),
          // An invalid threshold can only be here while compression is off.
          compressionThreshold: Math.max(2000, Math.trunc(Number(form.compressionThreshold)) || 8000),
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
  const checkbox = (name: Toggle, label: string, help: string) => (
    <div className={styles.check}>
      <input type="checkbox" {...describe(name)} checked={form[name]} onChange={(e) => set(name, e.target.checked)} />
      <label htmlFor={name}>{label}</label>
      <p id={`${name}-help`} className={ui.help}>{help}</p>
    </div>
  );
  const number = (name: 'maxAgentIterations' | 'maxOutputTokens' | 'llmMaxAttempts' | 'compressionThreshold', label: string, help: string, limits: { min: number; max?: number; placeholder?: string }) => (
    <div className={ui.field}>
      <label htmlFor={name} className={ui.label}>{label}</label>
      <input type="number" className={`${ui.input} ${styles.short}`} {...describe(name)} {...limits} value={form[name]} onChange={(e) => set(name, e.target.value)} />
      {notes(name, help)}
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
          <label htmlFor="model" className={ui.label}>{t('settings.selectModelLabel')}</label>
          <select
            id="model"
            name={isCustom ? undefined : 'executorInfoId'}
            className={ui.input}
            required
            aria-invalid={!isCustom && errors.executorInfoId ? true : undefined}
            aria-describedby={!isCustom && errors.executorInfoId ? 'executorInfoId-error model-help' : 'model-help'}
            value={isCustom ? CUSTOM : modelId}
            onChange={(e) => {
              const custom = e.target.value === CUSTOM;
              setCustomModel(custom);
              setApiKey('');
              if (!custom) set('executorInfoId', e.target.value);
            }}
          >
            <option value="">{t('settings.selectModelPlaceholder')}</option>
            {!catalog && modelId && <option value={modelId}>{modelId}</option>}
            {catalog?.providers.map((p) => (
              <optgroup key={p.id} label={p.name}>
                {p.models.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
              </optgroup>
            ))}
            <option value={CUSTOM}>{t('settings.customModelOption')}</option>
          </select>
          {!isCustom && errors.executorInfoId && <p id="executorInfoId-error" className={ui.error}><Icon name="alert" />{t(errors.executorInfoId)}</p>}
          {modelsFailed && (
            <p className={ui.error} role="alert"><Icon name="alert" />{t('settings.modelsFailed')}</p>
          )}
          {modelsFailed && <button type="button" className={ui.button} onClick={() => void reload()}>{t('settings.modelsRetry')}</button>}
          <p id="model-help" className={ui.help}>{t('settings.selectModelHelp')}</p>
        </div>
        {isCustom && (
          <div className={ui.field}>
            <label htmlFor="executorInfoId" className={ui.label}>{t('settings.customModelLabel')}</label>
            <input type="text" className={`${ui.input} ${styles.code}`} {...describe('executorInfoId')} required value={form.executorInfoId} placeholder="anthropic:claude-opus-5-6" autoCapitalize="none" autoComplete="off" spellCheck={false} onChange={(e) => { setCustomModel(true); set('executorInfoId', e.target.value); }} />
            {notes('executorInfoId', t('settings.customModelHelp', { providers: catalog?.providers.map((p) => p.id).join(', ') ?? '' }))}
          </div>
        )}
        {provider?.keyEnv && (
          <div className={ui.field}>
            <label htmlFor="apiKey" className={ui.label}>{t('settings.apiKeyLabel', { provider: provider.name })}</label>
            <input type="password" id="apiKey" aria-describedby="apiKey-help" className={`${ui.input} ${styles.code}`} value={apiKey} autoComplete="off" spellCheck={false} onChange={(e) => { setApiKey(e.target.value); setResult(null); }} />
            <p id="apiKey-help" className={ui.help}>
              {t(provider.keySource === 'env' ? 'settings.apiKeyFromEnv' : provider.keySource === 'settings' ? 'settings.apiKeyFromSettings' : 'settings.apiKeyMissing', { env: provider.keyEnv })}
              {' '}{t('settings.apiKeyHelp')}
            </p>
          </div>
        )}
        <div className={ui.field}>
          <div className={styles.rangeHead}>
            <label htmlFor="llmTemperature" className={ui.label}>{t('settings.llmTemperatureLabel')}</label>
            <output htmlFor="llmTemperature" aria-live="off">{form.llmTemperature}</output>
          </div>
          <input type="range" className={styles.range} {...describe('llmTemperature')} min="0" max="1" step="0.1" disabled={temperatureOff} value={form.llmTemperature} onChange={(e) => set('llmTemperature', e.target.value)} />
          {notes('llmTemperature', t(temperatureOff ? 'settings.llmTemperatureOff' : 'settings.llmTemperatureHelp'))}
        </div>
        {number('maxOutputTokens', t('settings.outputTokensLabel'), t('settings.outputTokensHelp'), { min: 256, placeholder: t('settings.outputTokensPlaceholder') })}
      </Section>

      <Section title={t('settings.harnessSection')}>
        {number('maxAgentIterations', t('settings.maxIterationsLabel'), t('settings.maxIterationsHelp'), { min: 1, max: 200 })}
        {number('llmMaxAttempts', t('settings.attemptsLabel'), t('settings.attemptsHelp'), { min: 1, max: 10 })}
        <div className={ui.field}>
          <label htmlFor="verdictExecutorInfoId" className={ui.label}>{t('settings.verdictModelLabel')}</label>
          <select className={ui.input} {...describe('verdictExecutorInfoId')} value={form.verdictExecutorInfoId} onChange={(e) => set('verdictExecutorInfoId', e.target.value)}>
            <option value="">{t('settings.verdictModelOff')}</option>
            {!catalog && form.verdictExecutorInfoId && <option value={form.verdictExecutorInfoId}>{form.verdictExecutorInfoId}</option>}
            {catalog?.providers.map((p) => (
              <optgroup key={p.id} label={p.name}>
                {p.models.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
              </optgroup>
            ))}
          </select>
          {notes('verdictExecutorInfoId', t('settings.verdictModelHelp'))}
        </div>
        {checkbox('parallelToolCalls', t('settings.parallelLabel'), t('settings.parallelHelp'))}
        {checkbox('compressHistory', t('settings.compressLabel'), t(compressionOff ? 'settings.compressOff' : 'settings.compressHelp'))}
        {form.compressHistory && !compressionOff && number('compressionThreshold', t('settings.thresholdLabel'), t('settings.thresholdHelp'), { min: 2000 })}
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
