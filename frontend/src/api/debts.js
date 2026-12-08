// API module for /api/debts: one contact per person with a running ledger.
import { http } from './http'

/**
 * @typedef {Object} DebtContact
 * @property {number} id
 * @property {string} name
 * @property {number} balance           - > 0 they owe me, < 0 I owe them
 * @property {string|null} lastMovementDate - YYYY-MM-DD
 * @property {number} movementCount
 * @property {string} createdAt
 */

/**
 * @typedef {Object} DebtMovement
 * @property {number} id
 * @property {number} contactId
 * @property {number} amount        - signed: + they owe more, − they pay
 * @property {string} date          - YYYY-MM-DD
 * @property {string|null} note
 * @property {number} balanceAfter  - the contact's balance once this movement applies
 * @property {string} createdAt
 */

/** @typedef {{amount: number, date: string, note?: string}} MovementInput */

/** @returns {Promise<DebtContact[]>} open balances first */
export function listDebts() {
  return http.get('/debts')
}

/**
 * @param {{name: string, firstMovement?: MovementInput}} data
 * @returns {Promise<DebtContact>}
 */
export function createDebt(data) {
  return http.post('/debts', data)
}

/**
 * @param {number} id
 * @param {string} name
 * @returns {Promise<DebtContact>}
 */
export function renameDebt(id, name) {
  return http.put(`/debts/${id}`, { name })
}

/**
 * Deletes the contact and all its movements.
 * @param {number} id
 * @returns {Promise<null>}
 */
export function removeDebt(id) {
  return http.delete(`/debts/${id}`)
}

/**
 * @param {number} contactId
 * @returns {Promise<DebtMovement[]>} newest first
 */
export function listMovements(contactId) {
  return http.get(`/debts/${contactId}/movements`)
}

/**
 * @param {number} contactId
 * @param {MovementInput} data
 * @returns {Promise<DebtMovement>}
 */
export function addMovement(contactId, data) {
  return http.post(`/debts/${contactId}/movements`, data)
}

/**
 * @param {number} contactId
 * @param {number} movementId
 * @returns {Promise<null>}
 */
export function removeMovement(contactId, movementId) {
  return http.delete(`/debts/${contactId}/movements/${movementId}`)
}
