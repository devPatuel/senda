import { useEffect, useState } from 'react'
import {
  listDebts,
  createDebt,
  renameDebt,
  removeDebt,
  listMovements,
  addMovement,
  removeMovement,
} from '../api/debts'
import { formatCurrency, formatDate, todayISO } from '../lib/format'
import { Field, FormError, SubmitButton } from '../components/form'
import {
  ConfirmDialog,
  ErrorState,
  LoadingState,
  Modal,
  Notice,
} from '../components/ui'

// ---------------------------------------------------------------------------
// Constants and helpers
// ---------------------------------------------------------------------------

// A movement is stored signed: + raises what the person owes me, − lowers it
const KINDS = [
  { sign: 1, label: 'Me debe más', hint: 'o le pago lo que le debía' },
  { sign: -1, label: 'Me paga', hint: 'o le debo más' },
]

function translateDebtError(message) {
  if (!message) return 'Ha ocurrido un error inesperado'
  if (message.includes('already exists')) return 'Ya tienes una persona con ese nombre'
  if (message.includes('cannot be zero')) return 'El importe no puede ser cero'
  return message
}

function parseAmount(text) {
  return Number(String(text).replace(',', '.'))
}

/** "+19,00 €" / "−5,00 €": the sign is the point of a ledger line. */
function formatSigned(value) {
  const n = Number(value)
  return `${n > 0 ? '+' : n < 0 ? '−' : ''}${formatCurrency(Math.abs(n))}`
}

function balanceText(balance) {
  const n = Number(balance)
  if (n > 0) return { label: 'Te debe', tone: 'text-emerald-700' }
  if (n < 0) return { label: 'Le debes', tone: 'text-amber-700' }
  return { label: 'Saldada', tone: 'text-slate-500' }
}

// ---------------------------------------------------------------------------
// MovementFields — kind toggle + amount/date/note, shared by both forms
// ---------------------------------------------------------------------------

function MovementFields({ form, setForm, fieldErrors, amountOptional = false }) {
  function handleChange(e) {
    const { name, value } = e.target
    setForm((prev) => ({ ...prev, [name]: value }))
  }

  return (
    <>
      <div className="grid grid-cols-2 gap-2" role="group" aria-label="Tipo de movimiento">
        {KINDS.map((k) => (
          <button
            key={k.sign}
            type="button"
            aria-pressed={form.sign === k.sign}
            onClick={() => setForm((prev) => ({ ...prev, sign: k.sign }))}
            className={[
              'rounded-lg border px-3 py-2 text-left transition-colors',
              form.sign === k.sign
                ? 'border-emerald-600 bg-emerald-600 text-white'
                : 'border-slate-300 bg-white text-slate-700 hover:bg-slate-50',
            ].join(' ')}
          >
            <span className="block text-sm font-semibold">
              {k.sign > 0 ? '+ ' : '− '}
              {k.label}
            </span>
            <span className={['block text-xs', form.sign === k.sign ? 'text-emerald-50' : 'text-slate-500'].join(' ')}>
              {k.hint}
            </span>
          </button>
        ))}
      </div>

      <div className="grid grid-cols-2 gap-3">
        <Field
          label={amountOptional ? 'Importe (opcional)' : 'Importe'}
          name="amount"
          type="number"
          inputMode="decimal"
          step="0.01"
          min="0.01"
          placeholder="0,00"
          value={form.amount}
          onChange={handleChange}
          error={fieldErrors.amount}
        />
        <Field
          label="Fecha"
          name="date"
          type="date"
          value={form.date}
          onChange={handleChange}
          error={fieldErrors.date}
        />
      </div>

      <Field
        label="Nota (opcional)"
        name="note"
        type="text"
        placeholder="Ej.: Cena del viernes, Bizum"
        value={form.note}
        onChange={handleChange}
        error={fieldErrors.note}
      />
    </>
  )
}

const emptyMovement = () => ({ sign: 1, amount: '', date: todayISO(), note: '' })

function validateMovement(form, { optional = false } = {}) {
  const errors = {}
  if (optional && !form.amount.trim()) return errors
  const amt = parseAmount(form.amount)
  if (!form.amount.trim() || Number.isNaN(amt) || amt <= 0) {
    errors.amount = 'Introduce un importe válido y positivo'
  }
  if (!form.date) errors.date = 'Introduce una fecha'
  return errors
}

function toMovementPayload(form) {
  return {
    amount: form.sign * parseAmount(form.amount),
    date: form.date,
    note: form.note.trim() || undefined,
  }
}

// ---------------------------------------------------------------------------
// ContactForm — new person (with an optional first movement) or rename
// ---------------------------------------------------------------------------

function ContactForm({ contact, onClose, onSaved }) {
  const isEdit = Boolean(contact)
  const [name, setName] = useState(contact?.name ?? '')
  const [movement, setMovement] = useState(emptyMovement)
  const [fieldErrors, setFieldErrors] = useState({})
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)

  async function handleSubmit(e) {
    e.preventDefault()
    setError(null)

    const errors = isEdit ? {} : validateMovement(movement, { optional: true })
    if (!name.trim()) errors.name = 'Introduce el nombre de la persona'
    setFieldErrors(errors)
    if (Object.keys(errors).length > 0) return

    setSaving(true)
    try {
      if (isEdit) {
        await renameDebt(contact.id, name.trim())
      } else {
        const payload = { name: name.trim() }
        if (movement.amount.trim()) payload.firstMovement = toMovementPayload(movement)
        await createDebt(payload)
      }
      onSaved()
    } catch (err) {
      setError(translateDebtError(err.message))
      if (err.fieldErrors) setFieldErrors(err.fieldErrors)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal title={isEdit ? 'Cambiar nombre' : 'Nueva persona'} onClose={onClose} dismissable={!saving}>
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        <FormError message={error} />

        <Field
          label="Persona / entidad"
          name="name"
          type="text"
          placeholder="Ej.: Ana, Banco Sabadell"
          value={name}
          onChange={(e) => setName(e.target.value)}
          error={fieldErrors.name}
        />

        {!isEdit && (
          <>
            <p className="text-sm font-medium text-slate-700">Primer movimiento</p>
            <MovementFields form={movement} setForm={setMovement} fieldErrors={fieldErrors} amountOptional />
          </>
        )}

        <SubmitButton loading={saving} loadingText="Guardando…">
          {isEdit ? 'Guardar' : 'Añadir persona'}
        </SubmitButton>
      </form>
    </Modal>
  )
}

// ---------------------------------------------------------------------------
// MovementForm — add one line to a person's ledger
// ---------------------------------------------------------------------------

function MovementForm({ contact, onClose, onSaved }) {
  const [form, setForm] = useState(emptyMovement)
  const [fieldErrors, setFieldErrors] = useState({})
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)
  const balance = balanceText(contact.balance)

  async function handleSubmit(e) {
    e.preventDefault()
    setError(null)
    const errors = validateMovement(form)
    setFieldErrors(errors)
    if (Object.keys(errors).length > 0) return

    setSaving(true)
    try {
      await addMovement(contact.id, toMovementPayload(form))
      onSaved()
    } catch (err) {
      setError(translateDebtError(err.message))
      if (err.fieldErrors) setFieldErrors(err.fieldErrors)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal title={`Nuevo movimiento — ${contact.name}`} onClose={onClose} dismissable={!saving}>
      <p className="mb-4 text-sm text-slate-500">
        {balance.label}
        {Number(contact.balance) !== 0 && (
          <>
            :{' '}
            <span className="font-semibold text-slate-800">
              {formatCurrency(Math.abs(Number(contact.balance)))}
            </span>
          </>
        )}
      </p>
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        <FormError message={error} />
        <MovementFields form={form} setForm={setForm} fieldErrors={fieldErrors} />
        <SubmitButton loading={saving} loadingText="Guardando…">
          Guardar movimiento
        </SubmitButton>
      </form>
    </Modal>
  )
}

// ---------------------------------------------------------------------------
// HistoryPanel — the person's ledger, newest first
// ---------------------------------------------------------------------------

function HistoryPanel({ contact, reloadSignal, onClose, onAdd, onChanged }) {
  const [movements, setMovements] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [toDelete, setToDelete] = useState(null)
  const [deleting, setDeleting] = useState(false)
  const [actionError, setActionError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)

  useEffect(() => {
    let cancelled = false
    listMovements(contact.id)
      .then((list) => {
        if (!cancelled) {
          setMovements(list)
          setLoadError(null)
        }
      })
      .catch((err) => {
        if (!cancelled) setLoadError(err.message || 'No se ha podido cargar el historial')
      })
    return () => {
      cancelled = true
    }
  }, [contact.id, reloadKey, reloadSignal])

  async function handleDelete() {
    setDeleting(true)
    setActionError(null)
    try {
      await removeMovement(contact.id, toDelete.id)
      setToDelete(null)
      setReloadKey((k) => k + 1)
      onChanged()
    } catch (err) {
      setActionError(err.message || 'No se ha podido eliminar el movimiento')
    } finally {
      setDeleting(false)
    }
  }

  return (
    <Modal title={`Historial — ${contact.name}`} onClose={onClose}>
      <button
        type="button"
        onClick={onAdd}
        className="mb-3 w-full rounded-lg border border-dashed border-emerald-400 py-2 text-sm font-semibold text-emerald-700 transition-colors hover:bg-emerald-50"
      >
        + Añadir movimiento
      </button>

      {!movements && !loadError && <LoadingState label="Cargando historial…" />}

      {loadError && <ErrorState message={loadError} onRetry={() => setReloadKey((k) => k + 1)} />}

      {actionError && (
        <Notice tone="error" onClose={() => setActionError(null)}>
          {actionError}
        </Notice>
      )}

      {!loadError && movements && movements.length === 0 && (
        <p className="py-4 text-center text-sm text-slate-500">Aún no hay movimientos.</p>
      )}

      {!loadError && movements && movements.length > 0 && (
        <ul className="divide-y divide-slate-100">
          {movements.map((m) => (
            <li key={m.id} className="flex items-center gap-3 py-2.5">
              <div className="min-w-0 flex-1">
                <p
                  className={[
                    'text-sm font-semibold tabular-nums',
                    Number(m.amount) > 0 ? 'text-emerald-700' : 'text-amber-700',
                  ].join(' ')}
                >
                  {formatSigned(m.amount)}
                </p>
                <p className="truncate text-xs text-slate-500">
                  {formatDate(m.date)}
                  {m.note ? ` · ${m.note}` : ''}
                </p>
              </div>
              <div className="shrink-0 text-right text-xs text-slate-500">
                <p>Saldo</p>
                <p className="font-medium tabular-nums text-slate-700">{formatSigned(m.balanceAfter)}</p>
              </div>
              <button
                type="button"
                onClick={() => setToDelete(m)}
                aria-label={`Eliminar movimiento de ${formatSigned(m.amount)}`}
                className="shrink-0 rounded-lg p-2 text-slate-400 transition-colors hover:bg-red-50 hover:text-red-600"
              >
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-4 w-4" aria-hidden="true">
                  <path d="M3 6h18" />
                  <path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6" />
                  <path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" />
                </svg>
              </button>
            </li>
          ))}
        </ul>
      )}

      {toDelete && (
        <ConfirmDialog
          title="Eliminar movimiento"
          message={`¿Seguro que quieres eliminar el movimiento de ${formatSigned(toDelete.amount)} del ${formatDate(toDelete.date)}? El saldo se recalculará.`}
          confirmLabel="Eliminar"
          loading={deleting}
          onCancel={() => setToDelete(null)}
          onConfirm={handleDelete}
        />
      )}
    </Modal>
  )
}

// ---------------------------------------------------------------------------
// ContactCard
// ---------------------------------------------------------------------------

function ContactCard({ contact, onAdd, onHistory, onRename, onDelete }) {
  const balance = balanceText(contact.balance)
  const amount = Math.abs(Number(contact.balance))

  return (
    <li className="rounded-2xl border border-slate-200 bg-white p-4">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-semibold text-slate-900">{contact.name}</p>
          <p className="mt-0.5 text-xs text-slate-400">
            {contact.movementCount === 1 ? '1 movimiento' : `${contact.movementCount} movimientos`}
            {contact.lastMovementDate ? ` · último ${formatDate(contact.lastMovementDate)}` : ''}
          </p>
        </div>
        <div className="shrink-0 text-right">
          <p className="text-xs text-slate-500">{balance.label}</p>
          {amount > 0 && (
            <p className={['text-sm font-bold tabular-nums', balance.tone].join(' ')}>{formatCurrency(amount)}</p>
          )}
        </div>
      </div>

      <div className="mt-3 flex items-center gap-1">
        <button
          type="button"
          onClick={() => onAdd(contact)}
          className="flex items-center gap-1 rounded-lg bg-emerald-600 px-3 py-1.5 text-xs font-semibold text-white transition-colors hover:bg-emerald-700"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-3.5 w-3.5" aria-hidden="true">
            <path d="M12 5v14M5 12h14" />
          </svg>
          Movimiento
        </button>
        <button
          type="button"
          onClick={() => onHistory(contact)}
          className="rounded-lg px-3 py-1.5 text-xs font-semibold text-slate-600 transition-colors hover:bg-slate-100"
        >
          Historial
        </button>
        <button
          type="button"
          onClick={() => onRename(contact)}
          aria-label={`Cambiar el nombre de ${contact.name}`}
          className="rounded-lg p-1.5 text-slate-400 transition-colors hover:bg-slate-100 hover:text-slate-700"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-4 w-4" aria-hidden="true">
            <path d="M17 3a2.8 2.8 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z" />
          </svg>
        </button>
        <button
          type="button"
          onClick={() => onDelete(contact)}
          aria-label={`Eliminar a ${contact.name}`}
          className="ml-auto rounded-lg p-1.5 text-slate-400 transition-colors hover:bg-red-50 hover:text-red-600"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-4 w-4" aria-hidden="true">
            <path d="M3 6h18" />
            <path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6" />
            <path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" />
          </svg>
        </button>
      </div>
    </li>
  )
}

// ---------------------------------------------------------------------------
// ContactSection — one group of people
// ---------------------------------------------------------------------------

function ContactSection({ title, contacts, emptyText, ...handlers }) {
  return (
    <section>
      <h2 className="mb-3 text-base font-semibold text-slate-700">
        {title}
        {contacts.length > 0 && (
          <span className="ml-2 rounded-full bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-500">
            {contacts.length}
          </span>
        )}
      </h2>
      {contacts.length === 0 ? (
        <p className="rounded-2xl border border-dashed border-slate-300 bg-white px-4 py-8 text-center text-sm text-slate-500">
          {emptyText}
        </p>
      ) : (
        <ul className="space-y-3">
          {contacts.map((c) => (
            <ContactCard key={c.id} contact={c} {...handlers} />
          ))}
        </ul>
      )}
    </section>
  )
}

// ---------------------------------------------------------------------------
// DebtsPage — main export
// ---------------------------------------------------------------------------

export default function DebtsPage() {
  const [contacts, setContacts] = useState(null)
  const [error, setError] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const [loadedKey, setLoadedKey] = useState(null)
  const loading = loadedKey !== reloadKey

  const [formOpen, setFormOpen] = useState(false)
  const [renaming, setRenaming] = useState(null)
  const [adding, setAdding] = useState(null)
  const [historyId, setHistoryId] = useState(null)
  const [toDelete, setToDelete] = useState(null)
  const [deleting, setDeleting] = useState(false)

  useEffect(() => {
    let cancelled = false
    const key = reloadKey
    listDebts()
      .then((list) => {
        if (!cancelled) {
          setContacts(list)
          setError(null)
        }
      })
      .catch((err) => {
        if (!cancelled) setError(err.message || 'No se han podido cargar las deudas')
      })
      .finally(() => {
        if (!cancelled) setLoadedKey(key)
      })
    return () => {
      cancelled = true
    }
  }, [reloadKey])

  function reload() {
    setReloadKey((k) => k + 1)
  }

  async function handleDelete() {
    setDeleting(true)
    setActionError(null)
    try {
      await removeDebt(toDelete.id)
      reload()
    } catch (err) {
      setActionError(err.message || 'No se ha podido eliminar')
    } finally {
      setToDelete(null)
      setDeleting(false)
    }
  }

  const list = contacts ?? []
  const theyOweMe = list.filter((c) => Number(c.balance) > 0)
  const iOwe = list.filter((c) => Number(c.balance) < 0)
  const settled = list.filter((c) => Number(c.balance) === 0)
  const totalOwedToMe = theyOweMe.reduce((s, c) => s + Number(c.balance), 0)
  const totalIOwe = iOwe.reduce((s, c) => s - Number(c.balance), 0)
  // The history modal follows the list, so its title balance stays fresh after a change
  const history = list.find((c) => c.id === historyId) ?? null

  const handlers = {
    onAdd: setAdding,
    onHistory: (c) => setHistoryId(c.id),
    onRename: (c) => {
      setRenaming(c)
      setFormOpen(true)
    },
    onDelete: setToDelete,
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Deudas</h1>
        <button
          type="button"
          onClick={() => {
            setRenaming(null)
            setFormOpen(true)
          }}
          className="flex items-center gap-1.5 rounded-lg bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition-colors hover:bg-emerald-700"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" className="h-4 w-4" aria-hidden="true">
            <path d="M12 5v14M5 12h14" />
          </svg>
          Nueva persona
        </button>
      </div>

      {contacts && (
        <div className="grid grid-cols-2 gap-3">
          <section className="rounded-2xl border border-emerald-100 bg-emerald-50 p-4 text-center">
            <p className="text-xs font-medium text-emerald-700">Me deben</p>
            <p className="mt-1 text-2xl font-bold tabular-nums tracking-tight text-emerald-700">
              {formatCurrency(totalOwedToMe)}
            </p>
          </section>
          <section className="rounded-2xl border border-amber-100 bg-amber-50 p-4 text-center">
            <p className="text-xs font-medium text-amber-700">Debo</p>
            <p className="mt-1 text-2xl font-bold tabular-nums tracking-tight text-amber-700">
              {formatCurrency(totalIOwe)}
            </p>
          </section>
        </div>
      )}

      {actionError && (
        <Notice tone="error" onClose={() => setActionError(null)}>
          {actionError}
        </Notice>
      )}

      {loading && !contacts && <LoadingState label="Cargando deudas…" />}

      {error && !loading && <ErrorState message={error} onRetry={reload} />}

      {!error && contacts && (
        <>
          <div className="grid gap-6 sm:grid-cols-2">
            <ContactSection title="Me deben" contacts={theyOweMe} emptyText="Nadie te debe nada." {...handlers} />
            <ContactSection title="Debo" contacts={iOwe} emptyText="No debes nada a nadie." {...handlers} />
          </div>
          {settled.length > 0 && (
            <ContactSection title="Saldadas" contacts={settled} emptyText="" {...handlers} />
          )}
        </>
      )}

      {formOpen && (
        <ContactForm
          contact={renaming}
          onClose={() => {
            setFormOpen(false)
            setRenaming(null)
          }}
          onSaved={() => {
            setFormOpen(false)
            setRenaming(null)
            reload()
          }}
        />
      )}

      {history && (
        <HistoryPanel
          contact={history}
          reloadSignal={reloadKey}
          onClose={() => setHistoryId(null)}
          onAdd={() => setAdding(history)}
          onChanged={reload}
        />
      )}

      {adding && (
        <MovementForm
          contact={adding}
          onClose={() => setAdding(null)}
          onSaved={() => {
            setAdding(null)
            reload()
          }}
        />
      )}

      {toDelete && (
        <ConfirmDialog
          title="Eliminar persona"
          message={`¿Seguro que quieres eliminar a «${toDelete.name}»? Se borrará todo su historial y esta acción no se puede deshacer.`}
          confirmLabel="Eliminar"
          loading={deleting}
          onCancel={() => setToDelete(null)}
          onConfirm={handleDelete}
        />
      )}
    </div>
  )
}
