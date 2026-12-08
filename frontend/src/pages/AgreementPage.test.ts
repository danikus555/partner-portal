import { knownPeople, matchPeople } from './AgreementPage'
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
  it('teaching ticks Lecturer with ÕIS and Moodle', () => {
    expect(presetFor('TEACHING')).toMatchObject({ role: { value: 'LECTURER' }, systems: ['OIS', 'MOODLE'], extraAccess: true })
  })
  it('cooperation ticks Developer and asks what access is needed', () => {
    const preset = presetFor('COOPERATION')
    expect(preset.role?.value).toBe('DEVELOPER')
    expect(preset.commentHint).toMatch(/machine-to-machine/)
  })
  it('other types have no role', () => {
    expect(presetFor('OTHER').role).toBeUndefined()
  })
})
