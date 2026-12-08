# ADR 0012 — Deudas por persona con movimientos con signo

- **Fecha:** 08/12/2026
- **Estado:** aceptada (sustituye el modelo de deudas de la fase 2)

## Contexto
Una deuda era un importe fijo con abonos que no podían superar lo pendiente. En la vida
real las deudas con una persona van y vienen: te debe 19 €, te paga 5 y al mes te debe 27
más. Había que crear deudas sueltas con el mismo nombre escrito a mano, sin un registro
común ni un saldo por persona.

## Decisión
- `debt_contacts`: una ficha por persona (nombre único por usuario sin distinguir mayúsculas).
- `debt_movements`: el historial, con **importe con signo** (`<> 0`): positivo = la persona
  me debe más, negativo = me paga o le debo más.
- El **saldo** es `SUM(amount)` y no se guarda: se calcula al leer, así nunca se
  desincroniza con el historial. Puede cambiar de signo; no hay campo de dirección.
- La migración V37 pasa cada deuda antigua a la ficha de su persona (importe original con
  el concepto como nota, y cada abono con el signo contrario) y borra `debts` y
  `debt_payments` en la misma transacción.
- Los movimientos no se editan: se borran y se vuelven a crear (como los abonos).

## Alternativas descartadas
- **Mantener deudas y abonos, permitiendo abonos por encima del pendiente**: seguía sin
  agrupar por persona ni permitir "me debe más" sin crear otra deuda.
- **Guardar el saldo en la ficha**: más rápido de listar, pero con dos fuentes de verdad.
  Con el volumen de una persona (decenas de movimientos) sumar al leer es inmediato.

## Consecuencias
- (+) Un registro único por persona, con el saldo tras cada movimiento (`balanceAfter`).
- (+) El patrimonio neto separa a favor / en contra por el signo del saldo, sin *clamp*.
- (−) Cambia la API de `/api/debts` (solo la usa el frontend web).
- (−) Se pierde la "dirección" explícita: se deduce del signo.
