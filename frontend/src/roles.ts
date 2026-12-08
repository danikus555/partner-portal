import type { Schemas } from './api/client'

export type SuggestedRole = Schemas['SuggestedRole']
export type AgreementType = Schemas['AgreementType']
export type ExternalSystem = Schemas['ExternalSystem']
export type Affiliation = Schemas['AffiliationType']
export type SystemEnvironment = Schemas['SystemEnvironment']
export type FunctionalRole = Exclude<Affiliation, 'PARTNER'>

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

export const ENVIRONMENTS: SystemEnvironment[] = ['TEST', 'LIVE']

/**
 * What a person can get under each kind of agreement (the backend checks the same rules):
 * SERVICE (and OTHER): the partner relationship and a named account only, no role, no systems.
 * TEACHING and COOPERATION: Lecturer or Developer, with access to other systems. A developer also
 * names the TEST/LIVE environments and may get a service (machine-to-machine) account.
 */
export interface RolePreset {
  /** Roles that may be chosen; empty when the agreement gives none. */
  roles: FunctionalRole[]
  /** The role chosen at first. */
  role?: FunctionalRole
  systems: ExternalSystem[]
  commentHint: string
}

export function presetFor(type: AgreementType): RolePreset {
  switch (type) {
    case 'TEACHING':
      return { roles: ['LECTURER', 'DEVELOPER'], role: 'LECTURER', systems: ['OIS', 'MOODLE'], commentHint: 'Courses or teacher roles needed' }
    case 'COOPERATION':
      return {
        roles: ['LECTURER', 'DEVELOPER'], role: 'DEVELOPER', systems: [],
        commentHint: 'e.g. simple account, machine-to-machine access, read or read/write',
      }
    default:
      return { roles: [], systems: [], commentHint: '' }
  }
}
