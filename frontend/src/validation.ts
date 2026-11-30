/** Estonian business registry code: 8 digits with a modulus-11 check digit (same rule as the backend). */
export function isValidRegistryCode(value: string): boolean {
  if (!/^[0-9]{8}$/.test(value)) return false
  const digits = value.slice(0, 7).split('').map(Number)
  const weighted = (start: number) => digits.reduce((sum, d, i) => sum + d * (start + i), 0) % 11
  let check = weighted(1)
  if (check === 10) {
    check = weighted(3)
    if (check === 10) check = 0
  }
  return check === Number(value[7])
}

export function isValidEmail(value: string): boolean {
  return /^[^@\s]{1,64}@[^@\s]+\.[^@\s]{2,}$/.test(value.trim()) && value.length <= 254
}
