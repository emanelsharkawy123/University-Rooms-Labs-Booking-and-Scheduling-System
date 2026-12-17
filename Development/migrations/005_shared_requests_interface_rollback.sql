/*
  UniCalDB rollback draft 005 — Shared Requests interface
  NON-DESTRUCTIVE AND FAIL-CLOSED. DO NOT EXECUTE.

  No rollback is attempted: request status history and any future audit or
  notification evidence must remain preserved. Operationally disable the
  M3 application/API interface while retaining the database objects and data.
  This file is an inventory and stop gate, not an executable rollback.

  Forward migration object inventory (all definition hashes intentionally NULL):
    Tables: none in this blocked draft.
    Procedures: none in this blocked draft.
    Views: none in this blocked draft.
    Triggers: none in this blocked draft.
    Constraints/indexes/types: none in this blocked draft.
  There are zero object-definition hash placeholders because no M3 objects
  were created by the forward draft.
*/
SET NOCOUNT ON;

DECLARE @expectedM3ObjectCount int=NULL; -- REQUIRED only after an approved implementation exists.
IF @expectedM3ObjectCount IS NULL
    THROW 55050, 'FAIL-CLOSED: rollback is not executable; retain database evidence and disable the M3 application interface operationally.', 1;

THROW 55051, 'FAIL-CLOSED: no schema or data rollback is authorized; preserve all request and audit history.', 1;
