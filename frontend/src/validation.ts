/** Business registry code (registrikood): digits only, up to 10 (same rule as the backend). */
export function isValidRegistryCode(value: string): boolean {
  return /^[0-9]{1,10}$/.test(value)
}

export function isValidEmail(value: string): boolean {
  return /^[^@\s]{1,64}@[^@\s]+\.[^@\s]{2,}$/.test(value.trim()) && value.length <= 254
}

/** Estonian personal code (isikukood): 11 digits. Only the length is checked (same rule as the backend), so test codes work. */
export function isValidEstonianPersonalCode(value: string): boolean {
  return /^[0-9]{11}$/.test(value)
}

/** A national identifier as the backend accepts it: Estonian codes have 11 digits, others 4 to 32 letters, digits or '-'. */
export function isValidNationalId(country: string, value: string): boolean {
  if (!/^[A-Z]{2}$/.test(country)) return false
  if (country === 'EE') return isValidEstonianPersonalCode(value)
  return /^[A-Z0-9-]{4,32}$/.test(value.toUpperCase())
}
