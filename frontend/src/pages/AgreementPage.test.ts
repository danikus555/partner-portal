import { accessRequestBodies, emptyPerson, knownPeople, matchPeople, roleAccessProblem, type Person } from './AgreementPage'
import { presetFor } from '../roles'
import type { Schemas } from '../api/client'

const partner = {
  contactPersons: [{ id: '1', firstName: 'Mari', lastName: 'Maasikas', email: 'mari@partner.ee' }],
  proposedWorkers: [
    { id: '2', firstName: 'Jaan', lastName: 'Tamm', email: 'jaan@partner.ee', validFrom: '2027-01-01', validUntil: '2027-06-30', suggestedRole: 'DEVELOPER' },
    { id: '3', firstName: 'Mari', lastName: 'Maasikas', email: 'MARI@partner.ee', validFrom: '2027-01-01', validUntil: '2027-06-30' },
  ],
} as unknown as Schemas['Partner']

describe('add-person autofill', () => {
  const people = knownPeople(partner)

  it('lists proposed people and contact persons once per e-mail', () => {
    expect(people.map((p) => p.email.toLowerCase())).toEqual(['jaan@partner.ee', 'mari@partner.ee'])
    expect(people[0].source).toBe('proposed as developer')
  })

  it('suggests people after two typed letters of a name or e-mail', () => {
    expect(matchPeople(people, { firstName: 'M', lastName: '', email: '' })).toEqual([])
    expect(matchPeople(people, { firstName: 'ma', lastName: '', email: '' }).map((p) => p.lastName)).toEqual(['Maasikas'])
    expect(matchPeople(people, { firstName: '', lastName: '', email: 'jaan@' }).map((p) => p.firstName)).toEqual(['Jaan'])
    expect(matchPeople(people, { firstName: 'Ma', lastName: 'Ta', email: '' })).toEqual([])
  })

  it('stops suggesting once the person is filled in', () => {
    const jaan = people[0]
    expect(matchPeople(people, { firstName: jaan.firstName, lastName: jaan.lastName, email: jaan.email })).toEqual([])
  })
})

describe('role presets by agreement type', () => {
  it('a service agreement offers no role and no systems', () => {
    expect(presetFor('SERVICE')).toMatchObject({ roles: [], systems: [] })
  })
  it('teaching starts with Lecturer and ÕIS + Moodle, and also offers Developer', () => {
    expect(presetFor('TEACHING')).toMatchObject({ roles: ['LECTURER', 'DEVELOPER'], role: 'LECTURER', systems: ['OIS', 'MOODLE'] })
  })
  it('cooperation starts with Developer and asks what access is needed', () => {
    const preset = presetFor('COOPERATION')
    expect(preset.role).toBe('DEVELOPER')
    expect(preset.roles).toContain('LECTURER')
    expect(preset.commentHint).toMatch(/machine-to-machine/)
  })
})

describe('access requests from the form', () => {
  const filled = (type: Parameters<typeof emptyPerson>[0], patch: Partial<Person> = {}): Person => ({
    ...emptyPerson(type), firstName: 'Neo', lastName: 'Andersen', email: 'neo@devops.ee', nationalId: '38001085718',
    validFrom: '2026-12-08', validUntil: '2027-01-29', ...patch,
  })

  it('a service agreement sends only the partner relationship, whatever was ticked', () => {
    const [body, ...rest] = accessRequestBodies('a1', 'SERVICE', filled('SERVICE', { role: 'DEVELOPER', systems: ['MOODLE'] }))
    expect(rest).toEqual([])
    expect(body.affiliations).toEqual(['PARTNER'])
    expect(body.additionalAccess).toBeUndefined()
  })

  it('a developer with a named account sends the systems and environments', () => {
    const p = filled('COOPERATION', { systems: ['OIS', 'MOODLE'], environments: ['TEST'], comment: 'read only' })
    expect(roleAccessProblem('COOPERATION', p)).toBeUndefined()
    const [body] = accessRequestBodies('a1', 'COOPERATION', p)
    expect(body.affiliations).toEqual(['PARTNER', 'DEVELOPER'])
    expect(body.additionalAccess).toEqual({ systems: ['OIS', 'MOODLE'], otherSystems: undefined, comment: 'read only', environments: ['TEST'] })
  })

  it('a developer must choose the environment', () => {
    expect(roleAccessProblem('COOPERATION', filled('COOPERATION', { systems: ['MOODLE'] }))).toMatch(/TEST or LIVE/)
  })

  it('a machine-to-machine account is one request per environment', () => {
    const p = filled('COOPERATION', { account: 'SERVICE', serviceSystem: 'moodle', environments: ['LIVE', 'TEST'] })
    const bodies = accessRequestBodies('a1', 'COOPERATION', p)
    expect(bodies.map((b) => [b.serviceSystem, b.serviceEnvironment])).toEqual([['moodle', 'TEST'], ['moodle', 'LIVE']])
    expect(bodies.every((b) => b.affiliations.includes('DEVELOPER'))).toBe(true)
  })

  it('a lecturer under a cooperation agreement is allowed, without environments', () => {
    const [body] = accessRequestBodies('a1', 'COOPERATION', filled('COOPERATION', { role: 'LECTURER', systems: ['MOODLE'], environments: ['TEST'] }))
    expect(body.affiliations).toEqual(['PARTNER', 'LECTURER'])
    expect(body.additionalAccess?.environments).toBeUndefined()
  })
})
