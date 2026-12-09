import type { Schemas } from '../api/client'
import { t } from '../i18n'
import { Field } from './ui'

export type AgreementType = Schemas['AgreementType']
export const AGREEMENT_TYPES: AgreementType[] = ['SERVICE', 'COOPERATION', 'OTHER']

/** Name of a type in the UI language. */
export function agreementTypeLabel(type: AgreementType): string {
  switch (type) {
    case 'SERVICE': return t('Service')
    case 'COOPERATION': return t('Cooperation')
    default: return t('Other')
  }
}

/** What each type means; shown under the choice. */
export function agreementTypeHint(type: AgreementType): string {
  switch (type) {
    case 'SERVICE': return t('Services such as electrical work, cleaning or a café. People get a named account at most, no access to other systems.')
    case 'COOPERATION': return t('Teaching or development, e.g. lectures of mathematics or building a system. People can be Lecturers or Developers with access to systems.')
    default: return t('Anything else; describe it below. People get a named account at most, no access to other systems.')
  }
}

export function workPlaceholder(type: AgreementType): string {
  switch (type) {
    case 'SERVICE': return t('e.g. café in the Mare building, cleaning, electrical work')
    case 'COOPERATION': return t('e.g. lectures of chemistry, developing the timetable system')
    default: return t('What the work is')
  }
}

/** The agreement type and the work description, as one pair of fields (registration, partner and agreement forms). */
export function WorkTypeFields({ type, description, onChange, descriptionLabel }: {
  type: AgreementType
  description: string
  onChange: (type: AgreementType, description: string) => void
  descriptionLabel?: string
}) {
  return (
    <>
      <Field label={t('Agreement type')} hint={agreementTypeHint(type)}>
        <select value={type} onChange={(e) => onChange(e.target.value as AgreementType, description)}>
          {AGREEMENT_TYPES.map((a) => <option key={a} value={a}>{agreementTypeLabel(a)}</option>)}
        </select>
      </Field>
      <Field label={descriptionLabel ?? t('Work description')}>
        <input value={description} maxLength={500} placeholder={workPlaceholder(type)} onChange={(e) => onChange(type, e.target.value)} />
      </Field>
    </>
  )
}
