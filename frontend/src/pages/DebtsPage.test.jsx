import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import DebtsPage from './DebtsPage'
import {
  listDebts,
  createDebt,
  renameDebt,
  listMovements,
  addMovement,
  removeMovement,
} from '../api/debts'

vi.mock('../api/debts', () => ({
  listDebts: vi.fn(),
  createDebt: vi.fn(),
  renameDebt: vi.fn(),
  removeDebt: vi.fn(),
  listMovements: vi.fn(),
  addMovement: vi.fn(),
  removeMovement: vi.fn(),
}))

// Names distinct from UI labels like "Me deben" / "Debo"
const RODRIGO = {
  id: 1, name: 'Rodrigo', balance: 41, lastMovementDate: '2026-12-08', movementCount: 3,
  createdAt: '2026-11-02T10:00:00Z',
}
const MARTA = {
  id: 2, name: 'Marta', balance: -15, lastMovementDate: '2026-11-05', movementCount: 2,
  createdAt: '2026-11-01T10:00:00Z',
}
const PAU = {
  id: 3, name: 'Pau', balance: 0, lastMovementDate: '2026-10-01', movementCount: 2,
  createdAt: '2026-10-01T10:00:00Z',
}

const LEDGER = [
  { id: 13, contactId: 1, amount: 27, date: '2026-12-08', note: 'Concierto', balanceAfter: 41 },
  { id: 12, contactId: 1, amount: -5, date: '2026-11-15', note: 'Bizum', balanceAfter: 14 },
  { id: 11, contactId: 1, amount: 19, date: '2026-11-02', note: 'Cena', balanceAfter: 19 },
]

describe('DebtsPage', () => {
  beforeEach(() => {
    vi.resetAllMocks()
    listDebts.mockResolvedValue([RODRIGO, MARTA, PAU])
  })

  it('groups people by the sign of their balance and totals each side', async () => {
    render(<DebtsPage />)

    await screen.findByText('Rodrigo')
    const owed = screen.getByRole('heading', { name: /Me deben/ }).closest('section')
    const owe = screen.getByRole('heading', { name: /^Debo/ }).closest('section')
    const settled = screen.getByRole('heading', { name: /Saldadas/ }).closest('section')

    expect(within(owed).getByText('Rodrigo')).toBeInTheDocument()
    expect(within(owe).getByText('Marta')).toBeInTheDocument()
    expect(within(owe).getByText('Le debes')).toBeInTheDocument()
    expect(within(settled).getByText('Pau')).toBeInTheDocument()

    // Summary cards: 41 owed to me, 15 I owe
    expect(screen.getAllByText(/41,00\s€/).length).toBeGreaterThan(0)
    expect(screen.getAllByText(/15,00\s€/).length).toBeGreaterThan(0)
  })

  it('adds a payment as a negative movement', async () => {
    addMovement.mockResolvedValue({ id: 14 })
    const user = userEvent.setup()
    render(<DebtsPage />)

    const card = (await screen.findByText('Rodrigo')).closest('li')
    await user.click(within(card).getByRole('button', { name: /Movimiento/ }))

    await user.click(screen.getByRole('button', { name: /Me paga/ }))
    await user.type(screen.getByLabelText('Importe'), '5')
    await user.type(screen.getByLabelText('Nota (opcional)'), 'Bizum')
    await user.click(screen.getByRole('button', { name: 'Guardar movimiento' }))

    await waitFor(() =>
      expect(addMovement).toHaveBeenCalledWith(1, expect.objectContaining({ amount: -5, note: 'Bizum' })),
    )
  })

  it('adds a new debt on top as a positive movement', async () => {
    addMovement.mockResolvedValue({ id: 14 })
    const user = userEvent.setup()
    render(<DebtsPage />)

    const card = (await screen.findByText('Rodrigo')).closest('li')
    await user.click(within(card).getByRole('button', { name: /Movimiento/ }))
    await user.type(screen.getByLabelText('Importe'), '27.50')
    await user.click(screen.getByRole('button', { name: 'Guardar movimiento' }))

    await waitFor(() =>
      expect(addMovement).toHaveBeenCalledWith(1, expect.objectContaining({ amount: 27.5 })),
    )
  })

  it('creates a person with an optional first movement', async () => {
    createDebt.mockResolvedValue({ id: 4 })
    const user = userEvent.setup()
    render(<DebtsPage />)

    await screen.findByText('Rodrigo')
    await user.click(screen.getByRole('button', { name: /Nueva persona/ }))
    await user.type(screen.getByLabelText('Persona / entidad'), 'Sofía')
    await user.type(screen.getByLabelText('Importe (opcional)'), '40')
    await user.type(screen.getByLabelText('Nota (opcional)'), 'Cena')
    await user.click(screen.getByRole('button', { name: 'Añadir persona' }))

    await waitFor(() =>
      expect(createDebt).toHaveBeenCalledWith({
        name: 'Sofía',
        firstMovement: expect.objectContaining({ amount: 40, note: 'Cena' }),
      }),
    )
  })

  it('creates a person without movements when the amount is empty', async () => {
    createDebt.mockResolvedValue({ id: 4 })
    const user = userEvent.setup()
    render(<DebtsPage />)

    await screen.findByText('Rodrigo')
    await user.click(screen.getByRole('button', { name: /Nueva persona/ }))
    await user.type(screen.getByLabelText('Persona / entidad'), 'Sofía')
    await user.click(screen.getByRole('button', { name: 'Añadir persona' }))

    await waitFor(() => expect(createDebt).toHaveBeenCalledWith({ name: 'Sofía' }))
  })

  it('translates a duplicate name', async () => {
    createDebt.mockRejectedValue(new Error('A contact with this name already exists'))
    const user = userEvent.setup()
    render(<DebtsPage />)

    await screen.findByText('Rodrigo')
    await user.click(screen.getByRole('button', { name: /Nueva persona/ }))
    await user.type(screen.getByLabelText('Persona / entidad'), 'rodrigo')
    await user.click(screen.getByRole('button', { name: 'Añadir persona' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Ya tienes una persona con ese nombre')
  })

  it('renames a person', async () => {
    renameDebt.mockResolvedValue({ ...RODRIGO, name: 'Rodri' })
    const user = userEvent.setup()
    render(<DebtsPage />)

    await screen.findByText('Rodrigo')
    await user.click(screen.getByRole('button', { name: 'Cambiar el nombre de Rodrigo' }))
    await user.clear(screen.getByLabelText('Persona / entidad'))
    await user.type(screen.getByLabelText('Persona / entidad'), 'Rodri')
    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    await waitFor(() => expect(renameDebt).toHaveBeenCalledWith(1, 'Rodri'))
  })

  it('shows the signed ledger with running balance and deletes a line', async () => {
    listMovements.mockResolvedValue(LEDGER)
    removeMovement.mockResolvedValue(null)
    const user = userEvent.setup()
    render(<DebtsPage />)

    const card = (await screen.findByText('Rodrigo')).closest('li')
    await user.click(within(card).getByRole('button', { name: 'Historial' }))

    const dialog = await screen.findByRole('dialog')
    await within(dialog).findByText(/Bizum/)
    expect(within(dialog).getByText(/−5,00\s€/)).toBeInTheDocument()
    expect(within(dialog).getByText(/\+14,00\s€/)).toBeInTheDocument()

    await user.click(within(dialog).getByRole('button', { name: /Eliminar movimiento de −5,00/ }))
    await user.click(screen.getByRole('button', { name: 'Eliminar' }))

    await waitFor(() => expect(removeMovement).toHaveBeenCalledWith(1, 12))
  })
})
