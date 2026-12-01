### New Features (layered - `states:` in the CoreService, issue 320)

#### A layered entity's `states:` and `@stamp` are written in its CoreService: a command per move, the 409, the delete guard
- Why: many teams keep layered on purpose - controller, service, repository, the entity plain data. A layered project that
  declared `states:` got the initial state only and a warning (3.0.261125 made the warning say so); each lifecycle was then a
  hand-written transition table, a command endpoint, the stamps and their tests - the code the DSL already describes.
- Before: layered with `states:` - no command endpoint, no check of the state, no `@stamp`, no delete guard; the state and the
  stamp fields writable by any update.
- After: the layered bundles (`jpa-springboot-v3`, `jpa-springboot-kt`, `mybatis-springboot`, `mongo-springboot`,
  `mongo-springboot-kt`) carry a new rule set, `jpa-service-state`. For each move of `states:` the CoreService gets
  `approve(id)` - the row loaded (404), `accessWrite(entity, "approve")` where the entity says who may write it, the state checked
  by `requireStatus(entity, "approve", ...)` (409 `state.Device.status.approve`, the code and message of the DDD rule sets), the
  move, the `@stamp` times, an empty `protected void onApprove(Device entity)` the developer's `DeviceService` may override, and
  the save (JPA `save`, MyBatis `write` and read back, MongoDB `write`) - and `POST /{id}/approve` in the controller, a GraphQL
  mutation where GraphQL is on, and `canApprove(dto)` / `approve(id)` in the TypeScript client. `delete:` is checked by the
  CoreService's `checkDeletable(entity)` before a delete by id or key and before a delete by search removes any row (409
  `state.Device.status.delete`). The state field and the stamps are read-only in requests (`@JsonProperty(READ_ONLY)`, not
  written by the mapper, `readOnly: true` in the client's field metadata) and a new row starts in the initial state.
  `GET /schema/info` with `schemaInfo: model` lists the moves and `delete` with `["state"]`. Several start states, one command of
  two lifecycles (each checked before either moves), `@stamp(field.STATE)`, `@stamp(A, B)` and an inherited `@stamp` are written
  as in ddd. No DSL word, annotation or setting is added: declaring `states:` is the opt-in.
- Said, not written: a move whose command `commands:` gives parameters (those stay ddd/hexagonal), an entity without a service,
  a `@readonly` one, a composite key, and a `@stamp` on an entity without `states:`. The unenforced-rule warning no longer names
  `states:` or `@stamp` for a plain layered bundle, and counts only the commands that are no move.
- Unchanged: a layered entity without `states:`, every ddd and hexagonal project (an `@editable` root keeps its warning), the
  2.x-compatible output, and a selection that adds a `ddd-*` or `hex-*` rule set to a layered bundle (`rules = ['ddd-state']`,
  or a composed list such as the Kotlin `[jpa-springboot-kt, ddd-aggregate, ...]` the rule guide shows): only a plain layered
  bundle gets `jpa-service-state`'s output. The templates' delete by search takes one inline slot, `deleteFound`, empty unless a
  delete guard is written.
- Checked: `LayeredLifecycleTest` generates each layered mode (JPA, MyBatis, MongoDB; Java and Kotlin) and checks the
  command, the check, the stamps, the hook, the save, the endpoint, the GraphQL mutation, the read-only fields, the delete
  guard, the TypeScript client, the warnings, another domain's state enum, and what stays as it was - a hexagonal root,
  `ddd-state` (and `ddd-invariant`) added, the composed Kotlin list; `StateStampTest`, `SchemaInfoGenerationTest` and `ContractTestsTest` cover layered too. The pet store
  over MyBatis over HTTP (`ShopFlow`, H2): ship 200 with the state and the stamp, 409 from the wrong state, 403 for a customer
  and 401 for a visitor, the `onShip` hook refusing with nothing saved, a guarded delete 409 (by id and `POST /delete`), an
  update that sends the state changing nothing. `elasticore-template-ddd` (Java, contract tests of the `Loan` moves) runs
  green; the two MongoDB samples compiled with a lifecycle entity added for the check. All nine samples generate byte for byte what they did, but for the guides and the
  2.x stamp time; `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing /
  0 extra; `diffCoverage` 94.0%.
- Files: `ServiceStateRules` (new), `RuleCatalog`, `SpecFactory`, `EntitySpec`, `DddStateRules`, `DddDeriveRules`,
  `ServiceAccessRules`, `FieldFacts`, `SchemaActions`, `TypeScriptApiRules`, `ContractTestSource`, `RulesGenRunner`,
  `RulesVerifyRunner`, the v3, Kotlin, MyBatis and MongoDB service templates; `LayeredLifecycleTest` (new), `StateStampTest`,
  `IndexColumnsTest`, `SchemaInfoGenerationTest`; the pet store over MyBatis (`PurchaseOrder` ship / cancel, `ShopFlow`); the DSL,
  rule, env and annotation guides (en, ko).
