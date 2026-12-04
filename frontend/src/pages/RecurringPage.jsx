import { useEffect, useState } from 'react'
import {
  getRecurring,
  createRecurring,
  updateRecurring,
  removeRecurring,
} from '../api/recurring'
import { listCategories } from '../api/categories'
import { getNetWorth } from '../api/networth'
import { formatCurrency, formatDate } from '../lib/format'
import { Field, FormError, SubmitButton } from '../components/form'
import { ConfirmDialog, EmptyState, ErrorState, LoadingState, Modal, Notice, SelectField } from '../components/ui'

const FREQUENCY_LABELS = {
  WEEKLY: 'Semanal',
  MONTHLY: 'Mensual',
  QUARTERLY: 'Trimestral',
  ANNUAL: 'Anual',
}
// Monthly and annual are the ones to tell apart at a glance; the rest stay neutral.
const FREQUENCY_BADGE = {
  MONTHLY: 'bg-sky-100 text-sky-700',
  ANNUAL: 'bg-amber-100 text-amber-800',
}
// Charges per year; the annual total is computed from the amount, not from the rounded monthly
// equivalent, so a weekly 10 € adds up to 520 € and not 519,96 €.
const CHARGES_PER_YEAR = { WEEKLY: 52, MONTHLY: 12, QUARTERLY: 4, ANNUAL: 1 }
const MONTHS = [
  'enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio',
  'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre',
]
// Index + 1 == ISO day of week (1=Monday .. 7=Sunday).
const WEEKDAYS = ['lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado', 'domingo']

function parseDecimal(raw) {
  return Number(String(raw).replace(',', '.'))
}

// True when an ISO end date falls within the next `days` days (today included).
function endingSoon(isoDate, days = 14) {
  if (!isoDate) return false
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  const horizon = new Date(today)
  horizon.setDate(horizon.getDate() + days)
  const end = new Date(`${isoDate}T00:00:00`)
  return end >= today && end <= horizon
}

function RecurringForm({ payment, categories, onClose, onSaved }) {
  const isEdit = Boolean(payment)
  const [form, setForm] = useState(() =>
    payment
      ? {
          name: payment.name,
          amount: String(payment.amount),
          frequency: payment.frequency,
          categoryId: String(payment.categoryId),
          dayOfMonth: String(payment.dayOfMonth),
          month: payment.month ? String(payment.month) : '1',
          dayOfWeek: payment.dayOfWeek ? String(payment.dayOfWeek) : '1',
          endDate: payment.endDate || '',
        }
      : {
          name: '',
          amount: '',
          frequency: 'MONTHLY',
          categoryId: String(categories[0]?.id ?? ''),
          dayOfMonth: '1',
          month: '1',
          dayOfWeek: '1',
          endDate: '',
        },
  )
  const [fieldErrors, setFieldErrors] = useState({})
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)

  function handleChange(e) {
    const { name, value } = e.target
    setForm((prev) => ({ ...prev, [name]: value }))
  }

  function validate() {
    const errors = {}
    if (!form.name.trim()) errors.name = 'Introduce un nombre'
    const amount = parseDecimal(form.amount)
    if (!form.amount.trim() || Number.isNaN(amount) || amount <= 0) {
      errors.amount = 'Importe mayor que 0'
    }
    if (!form.categoryId) errors.categoryId = 'Elige una categoría'
    if (form.frequency === 'WEEKLY') {
      const dow = Number(form.dayOfWeek)
      if (!Number.isInteger(dow) || dow < 1 || dow > 7) errors.dayOfWeek = 'Elige un día de la semana'
    } else {
      const day = Number(form.dayOfMonth)
      if (!Number.isInteger(day) || day < 1 || day > 31) errors.dayOfMonth = 'Día entre 1 y 31'
    }
    return errors
  }

  async function handleSubmit(e) {
    e.preventDefault()
    setError(null)
    const errors = validate()
    setFieldErrors(errors)
    if (Object.keys(errors).length > 0) return

    const payload = {
      name: form.name.trim(),
      amount: parseDecimal(form.amount),
      frequency: form.frequency,
      categoryId: Number(form.categoryId),
      // weekly payments ignore the day of month; send a harmless placeholder
      dayOfMonth: form.frequency === 'WEEKLY' ? 1 : Number(form.dayOfMonth),
      // month is the anchor for annual and quarterly payments
      month: form.frequency === 'ANNUAL' || form.frequency === 'QUARTERLY' ? Number(form.month) : null,
      // day of week only matters for weekly payments
      dayOfWeek: form.frequency === 'WEEKLY' ? Number(form.dayOfWeek) : null,
      endDate: form.endDate || null,
    }

    setSaving(true)
    try {
      if (isEdit) {
        await updateRecurring(payment.id, payload)
      } else {
        await createRecurring(payload)
      }
      onSaved()
    } catch (err) {
      setError(err.message || 'No se ha podido guardar el pago')
      if (err.fieldErrors) setFieldErrors(err.fieldErrors)
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal title={isEdit ? 'Editar pago recurrente' : 'Nuevo pago recurrente'} onClose={onClose} dismissable={!saving}>
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        <FormError message={error} />

        <Field
          label="Nombre"
          name="name"
          type="text"
          placeholder="Ej.: Netflix, seguro del coche"
          value={form.name}
          onChange={handleChange}
          error={fieldErrors.name}
        />

        <div className="grid grid-cols-2 gap-3">
          <Field
            label="Importe"
            name="amount"
            type="number"
            inputMode="decimal"
            step="0.01"
            placeholder="0,00"
            value={form.amount}
            onChange={handleChange}
            error={fieldErrors.amount}
          />
          <SelectField label="Frecuencia" name="frequency" value={form.frequency} onChange={handleChange}>
            <option value="WEEKLY">Semanal</option>
            <option value="MONTHLY">Mensual</option>
            <option value="QUARTERLY">Trimestral</option>
            <option value="ANNUAL">Anual</option>
          </SelectField>
        </div>

        <SelectField
          label="Categoría"
          name="categoryId"
          value={form.categoryId}
          onChange={handleChange}
          error={fieldErrors.categoryId}
        >
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </SelectField>

        <div className="grid grid-cols-2 gap-3">
          {(form.frequency === 'ANNUAL' || form.frequency === 'QUARTERLY') && (
            <SelectField label="Mes" name="month" value={form.month} onChange={handleChange}>
              {MONTHS.map((m, i) => (
                <option key={m} value={i + 1}>
                  {m.charAt(0).toUpperCase() + m.slice(1)}
                </option>
              ))}
            </SelectField>
          )}
          {form.frequency === 'WEEKLY' ? (
            <SelectField
              label="Día de la semana"
              name="dayOfWeek"
              value={form.dayOfWeek}
              onChange={handleChange}
              error={fieldErrors.dayOfWeek}
            >
              {WEEKDAYS.map((d, i) => (
                <option key={d} value={i + 1}>
                  {d.charAt(0).toUpperCase() + d.slice(1)}
                </option>
              ))}
            </SelectField>
          ) : (
            <Field
              label="Día del mes"
              name="dayOfMonth"
              type="number"
              inputMode="numeric"
              min="1"
              max="31"
              value={form.dayOfMonth}
              onChange={handleChange}
              error={fieldErrors.dayOfMonth}
            />
          )}
        </div>

        <Field
          label="Fecha límite de baja (opcional)"
          name="endDate"
          type="date"
          value={form.endDate}
          onChange={handleChange}
          error={fieldErrors.endDate}
        />

        <SubmitButton loading={saving} loadingText="Guardando…">
          {isEdit ? 'Guardar cambios' : 'Crear pago'}
        </SubmitButton>
      </form>
    </Modal>
  )
}

function todayIso() {
  const d = new Date()
  const month = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${month}-${day}`
}

// One category per chip, biggest cost first.
function summarizeByCategory(payments) {
  const byId = new Map()
  for (const p of payments) {
    const current = byId.get(p.categoryId) ?? { id: p.categoryId, name: p.categoryName, color: p.categoryColor, total: 0 }
    current.total += Number(p.monthlyEquivalent)
    byId.set(p.categoryId, current)
  }
  return [...byId.values()].sort((a, b) => b.total - a.total)
}

// Rounded down: this is a safety margin, so it must never promise a month that isn't there.
function monthsLabel(money, monthlyCost) {
  const months = Math.max(0, Math.floor((money / monthlyCost) * 10) / 10)
  return months.toLocaleString('es-ES', { maximumFractionDigits: 1 })
}

export default function RecurringPage() {
  const [payments, setPayments] = useState(null)
  const [categories, setCategories] = useState([])
  const [error, setError] = useState(null)
  const [actionError, setActionError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const [loadedKey, setLoadedKey] = useState(null)
  const loading = loadedKey !== reloadKey
  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState(null)
  const [toDelete, setToDelete] = useState(null)
  const [deleting, setDeleting] = useState(false)
  const [netWorth, setNetWorth] = useState(null)
  const [selectedCategories, setSelectedCategories] = useState([])

  useEffect(() => {
    let cancelled = false
    const key = reloadKey
    // Secondary: without it only the months of margin disappear, not the payments.
    getNetWorth()
      .then((result) => { if (!cancelled) setNetWorth(result) })
      .catch(() => { if (!cancelled) setNetWorth(null) })
    Promise.all([getRecurring(), listCategories({ type: 'EXPENSE' })])
      .then(([list, cats]) => {
        if (!cancelled) {
          setPayments(list)
          setCategories(cats)
          setError(null)
        }
      })
      .catch((err) => {
        if (!cancelled) setError(err.message || 'No se han podido cargar los pagos recurrentes')
      })
      .finally(() => {
        if (!cancelled) setLoadedKey(key)
      })
    return () => {
      cancelled = true
    }
  }, [reloadKey])

  function handleSaved() {
    setFormOpen(false)
    setEditing(null)
    setActionError(null)
    setReloadKey((k) => k + 1)
  }

  async function handleDelete() {
    setDeleting(true)
    setActionError(null)
    try {
      await removeRecurring(toDelete.id)
      setReloadKey((k) => k + 1)
    } catch (err) {
      setActionError(err.message || 'No se ha podido eliminar el pago')
    } finally {
      setToDelete(null)
      setDeleting(false)
    }
  }

  // A payment whose end date has passed no longer costs anything.
  const today = todayIso()
  const activePayments = (payments ?? []).filter((p) => !p.endDate || p.endDate >= today)
  const fixedMonthly = activePayments.reduce((sum, p) => sum + Number(p.monthlyEquivalent), 0)
  const categorySummary = summarizeByCategory(activePayments)
  // Ignore a selected category that has just lost its last payment.
  const activeFilter = selectedCategories.filter((id) => categorySummary.some((c) => c.id === id))
  const matchesFilter = (p) => activeFilter.length === 0 || activeFilter.includes(p.categoryId)
  const visiblePayments = (payments ?? []).filter(matchesFilter)
  const monthlyTotal = activePayments.filter(matchesFilter).reduce((sum, p) => sum + Number(p.monthlyEquivalent), 0)
  const annualTotal = activePayments
    .filter(matchesFilter)
    .reduce((sum, p) => sum + Number(p.amount) * CHARGES_PER_YEAR[p.frequency], 0)
  const showMonths = netWorth && fixedMonthly > 0

  function toggleCategory(id) {
    setSelectedCategories(
      activeFilter.includes(id) ? activeFilter.filter((c) => c !== id) : [...activeFilter, id],
    )
  }

  const noCategories = !loading && categories.length === 0

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Pagos recurrentes</h1>
        <button
          type="button"
          onClick={() => {
            setEditing(null)
            setFormOpen(true)
          }}
          disabled={noCategories}
          className="flex items-center gap-1.5 rounded-lg bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition-colors hover:bg-emerald-700 disabled:opacity-60"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" className="h-4 w-4" aria-hidden="true">
            <path d="M12 5v14M5 12h14" />
          </svg>
          Nuevo pago
        </button>
      </div>

      {payments && payments.length > 0 && (
        <section className="rounded-2xl border border-slate-200 bg-white p-6 text-center">
          <p className="text-sm text-slate-500">
            {activeFilter.length > 0 ? 'Coste mensual de lo seleccionado' : 'Gastos fijos al mes'}
          </p>
          <p className="mt-1 text-4xl font-bold tracking-tight text-slate-900">
            {formatCurrency(monthlyTotal)}
          </p>
          <p data-testid="annual-total" className="mt-1 text-sm text-slate-600">
            Al año: <span className="font-semibold tabular-nums text-slate-900">{formatCurrency(annualTotal)}</span>
          </p>
          <p className="mt-1 text-xs text-slate-400">Los pagos anuales cuentan como su importe / 12</p>
          {showMonths && (
            <div data-testid="fixed-cost-runway" className="mt-4 grid grid-cols-2 gap-2 border-t border-slate-100 pt-4">
              <div>
                <p className="text-2xl font-semibold tabular-nums text-slate-900">
                  {monthsLabel(Number(netWorth.liquid), fixedMonthly)} meses
                </p>
                <p className="text-xs text-slate-500">de gastos fijos, sin inversiones</p>
              </div>
              <div>
                <p className="text-2xl font-semibold tabular-nums text-slate-900">
                  {monthsLabel(Number(netWorth.liquid) + Number(netWorth.investments), fixedMonthly)} meses
                </p>
                <p className="text-xs text-slate-500">de gastos fijos, con inversiones</p>
              </div>
            </div>
          )}
        </section>
      )}

      {categorySummary.length > 0 && (
        <div className="flex gap-2 overflow-x-auto pb-1" role="group" aria-label="Filtrar por categoría">
          {categorySummary.map((c) => {
            const selected = activeFilter.includes(c.id)
            return (
              <button
                key={c.id}
                type="button"
                aria-pressed={selected}
                onClick={() => toggleCategory(c.id)}
                className={[
                  'flex shrink-0 items-center gap-2 rounded-xl border px-3 py-2 text-left text-sm transition-colors',
                  selected ? 'border-emerald-600 bg-emerald-50 text-emerald-900' : 'border-slate-200 bg-white text-slate-600 hover:border-slate-300',
                ].join(' ')}
              >
                <span className="h-2.5 w-2.5 shrink-0 rounded-full" style={{ backgroundColor: c.color }} aria-hidden="true" />
                <span>
                  <span className="block max-w-40 truncate font-medium">{c.name}</span>
                  <span className="block text-xs tabular-nums text-slate-500">{formatCurrency(c.total)}/mes</span>
                </span>
              </button>
            )
          })}
        </div>
      )}

      {actionError && (
        <Notice tone="error" onClose={() => setActionError(null)}>
          {actionError}
        </Notice>
      )}

      {loading && !payments && <LoadingState label="Cargando pagos recurrentes…" />}

      {error && !loading && (
        <ErrorState message={error} onRetry={() => setReloadKey((k) => k + 1)} />
      )}

      {noCategories && !error && (
        <EmptyState
          title="Necesitas una categoría de gasto"
          message="Crea al menos una categoría de gasto para poder registrar pagos recurrentes."
        />
      )}

      {!error && payments && payments.length === 0 && !noCategories && (
        <EmptyState
          title="Aún no hay pagos recurrentes"
          message="Registra tus suscripciones y seguros para anticipar los próximos cobros."
        />
      )}

      {!error && payments && payments.length > 0 && (
        <ul className="divide-y divide-slate-100 overflow-hidden rounded-2xl border border-slate-200 bg-white">
          {visiblePayments.map((p) => (
            <li key={p.id} className="flex items-center gap-3 px-4 py-3">
              <span
                className="h-5 w-5 shrink-0 rounded-full border border-slate-200"
                style={{ backgroundColor: p.categoryColor }}
                aria-hidden="true"
              />
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2">
                  <p className="truncate text-sm font-medium text-slate-900">{p.name}</p>
                  <span
                    className={[
                      'shrink-0 rounded px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide',
                      FREQUENCY_BADGE[p.frequency] ?? 'bg-slate-100 text-slate-600',
                    ].join(' ')}
                  >
                    {FREQUENCY_LABELS[p.frequency]}
                  </span>
                  {endingSoon(p.endDate) && (
                    <span className="shrink-0 rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-700">
                      Cancelar pronto
                    </span>
                  )}
                </div>
                <p className="truncate text-xs text-slate-500">
                  {p.frequency === 'WEEKLY' && p.dayOfWeek ? `Cada ${WEEKDAYS[p.dayOfWeek - 1]} · ` : ''}
                  {p.categoryName} · próximo {formatDate(p.nextDueDate)}
                </p>
                {p.endDate && (
                  <p className="truncate text-xs text-amber-600">Baja: {formatDate(p.endDate)}</p>
                )}
              </div>
              <div className="shrink-0 text-right">
                <p className="text-sm font-semibold tabular-nums text-slate-900">
                  {formatCurrency(p.amount)}
                </p>
                {p.changePct != null && Number(p.changePct) !== 0 && (
                  <p
                    className={[
                      'text-xs font-medium tabular-nums',
                      Number(p.changePct) > 0 ? 'text-red-600' : 'text-emerald-600',
                    ].join(' ')}
                    title={p.previousAmount != null ? `Antes ${formatCurrency(p.previousAmount)}` : undefined}
                  >
                    {Number(p.changePct) > 0 ? '▲ +' : '▼ −'}
                    {Math.abs(Number(p.changePct))}%
                  </p>
                )}
                {p.frequency !== 'MONTHLY' && (
                  <p className="text-xs text-slate-400 tabular-nums">
                    {formatCurrency(p.monthlyEquivalent)}/mes
                  </p>
                )}
              </div>
              <div className="flex shrink-0 items-center gap-0.5">
                <button
                  type="button"
                  onClick={() => {
                    setEditing(p)
                    setFormOpen(true)
                  }}
                  aria-label={`Editar ${p.name}`}
                  className="rounded-lg p-2 text-slate-400 transition-colors hover:bg-slate-100 hover:text-slate-700"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-4 w-4" aria-hidden="true">
                    <path d="M17 3a2.8 2.8 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z" />
                  </svg>
                </button>
                <button
                  type="button"
                  onClick={() => setToDelete(p)}
                  aria-label={`Eliminar ${p.name}`}
                  className="rounded-lg p-2 text-slate-400 transition-colors hover:bg-red-50 hover:text-red-600"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="h-4 w-4" aria-hidden="true">
                    <path d="M3 6h18" />
                    <path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6" />
                    <path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" />
                  </svg>
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}

      {formOpen && (
        <RecurringForm
          payment={editing}
          categories={categories}
          onClose={() => {
            setFormOpen(false)
            setEditing(null)
          }}
          onSaved={handleSaved}
        />
      )}

      {toDelete && (
        <ConfirmDialog
          title="Eliminar pago recurrente"
          message={`¿Seguro que quieres eliminar «${toDelete.name}»? Esta acción no se puede deshacer.`}
          confirmLabel="Eliminar"
          loading={deleting}
          onCancel={() => setToDelete(null)}
          onConfirm={handleDelete}
        />
      )}
    </div>
  )
}
