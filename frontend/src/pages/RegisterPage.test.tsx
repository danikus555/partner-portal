import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { RegisterPage } from './RegisterPage'

function fill(label: string, value: string) {
  return userEvent.type(screen.getAllByLabelText(new RegExp(`^${label}`))[0], value)
}

describe('RegisterPage', () => {
  afterEach(() => vi.restoreAllMocks())

  it('blocks submission with an invalid registry code and sends nothing', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
    render(<MemoryRouter><RegisterPage /></MemoryRouter>)
    await fill('Registry code', '12A456')
    await userEvent.click(screen.getByRole('button', { name: 'Submit registration' }))
    expect(screen.getByRole('alert')).toHaveTextContent('up to 10 digits')
    expect(fetchSpy).not.toHaveBeenCalled()
  })

  it('requires the privacy notice before sending', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
    render(<MemoryRouter><RegisterPage /></MemoryRouter>)
    await fill('Registry code', '12345678')
    await fill('Company name', 'Matemaatika OÜ')
    await fill('Work description', 'Lectures of mathematics')
    await fill('First name', 'Mari')
    await fill('Last name', 'Kask')
    await fill('Work e-mail', 'mari@matemaatika.ee')
    await userEvent.click(screen.getByRole('button', { name: 'Submit registration' }))
    expect(screen.getByRole('alert')).toHaveTextContent('privacy notice')
    expect(fetchSpy).not.toHaveBeenCalled()
  })

  it('submits a valid registration and shows the reference', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ referenceId: '7b0b5a43-1f0e-4a43-9a43-0f3c2f7f1a11', message: 'Thank you.' }), {
        status: 202, headers: { 'Content-Type': 'application/json' },
      }),
    )
    render(<MemoryRouter><RegisterPage /></MemoryRouter>)
    await fill('Registry code', '12345678')
    await fill('Company name', 'Matemaatika OÜ')
    await fill('Work description', 'Lectures of mathematics')
    await fill('First name', 'Mari')
    await fill('Last name', 'Kask')
    await fill('Work e-mail', 'mari@matemaatika.ee')
    await userEvent.click(screen.getByRole('checkbox'))
    await userEvent.click(screen.getByRole('button', { name: 'Submit registration' }))
    await screen.findByRole('heading', { name: 'Registration received' }).catch(() => { throw new Error(document.body.textContent ?? '') })
    expect(screen.getByText('7b0b5a43-1f0e-4a43-9a43-0f3c2f7f1a11')).toBeInTheDocument()
  })
})
