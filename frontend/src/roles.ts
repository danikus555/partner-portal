import type { Schemas } from './api/client'

export type SuggestedRole = Schemas['SuggestedRole']
export type AgreementType = Schemas['AgreementType']
export type ExternalSystem = Schemas['ExternalSystem']
export type Affiliation = Schemas['AffiliationType']

export const SUGGESTED_ROLES: { value: SuggestedRole; label: string }[] = [
  { value: 'LECTURER', label: 'Lecturer' },
  { value: 'DEVELOPER', label: 'Developer' },
  { value: 'OTHER', label: 'Other work' },
]

export const roleLabel = (role?: SuggestedRole) => SUGGESTED_ROLES.find((r) => r.value === role)?.label ?? ''

export const SYSTEMS: { value: ExternalSystem; label: string }[] = [
  { value: 'OIS', label: 'ÕIS' },
  { value: 'MOODLE', label: 'Moodle' },
  { value: 'VIROSOFT', label: 'Virosoft' },
  { value: 'OTHER', label: 'Other' },
]

/** What a person typically needs under each kind of agreement; the manager can change every choice. */
export interface RolePreset {
  /** The functional role that fits the agreement type, if any. */
  role?: { value: Affiliation; label: string }
  systems: ExternalSystem[]
  extraAccess: boolean
  commentHint: string
}

export function presetFor(type: AgreementType): RolePreset {
  switch (type) {
    case 'TEACHING':
      return { role: { value: 'LECTURER', label: 'Lecturer' }, systems: ['OIS', 'MOODLE'], extraAccess: true, commentHint: 'Courses or teacher roles needed' }
    case 'COOPERATION':
      return {
        role: { value: 'DEVELOPER', label: 'Developer' }, systems: [], extraAccess: true,
        commentHint: 'e.g. simple account, machine-to-machine access, read or read/write',
      }
    default:
      return { systems: [], extraAccess: false, commentHint: 'Roles, rights or courses, in free text' }
  }
}
