import ui from '../ui.module.css';
import { Icon } from '../Icon';
import { useLanguage } from '../i18n/useLanguage';
import type { usePersona } from './usePersona';

/** Persona texts come from the backend in English, whatever the interface language. */
export function PersonaField({ personas, persona, failed, choose }: ReturnType<typeof usePersona>) {
  const { t } = useLanguage();
  return (
    <div className={ui.field}>
      <label htmlFor="persona" className={ui.label}>{t('persona.label')}</label>
      {failed && <p id="persona-error" className={ui.error}><Icon name="alert" />{t('persona.errLoad')}</p>}
      <select
        id="persona"
        className={ui.input}
        value={persona?.id ?? ''}
        aria-describedby={failed ? 'persona-error persona-help' : 'persona-help'}
        onChange={(e) => choose(e.target.value)}
      >
        <option value="">{t('persona.none')}</option>
        {personas.map((p) => <option key={p.id} value={p.id}>{p.name} ({p.id})</option>)}
      </select>
      <p id="persona-help" className={ui.help}>
        {persona ? <span lang="en">{persona.profile}</span> : t('persona.help')}
      </p>
    </div>
  );
}
