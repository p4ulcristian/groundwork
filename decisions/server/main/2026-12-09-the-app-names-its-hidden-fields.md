# The app names its hidden fields; groundwork passes them to groundwork-access

> Decided by the user, 2026-12-09, from Iron Rainbow's shop devices (#2653). With groundwork-access v0.9.

**Decision:** the app map has `:hidden-fields`, `{field action}` (`{}` for none): a field of a handler's answer and the action an asker needs to see it. groundwork hands it to groundwork-access's `put-access-into-handlers`, which removes from every answer the named fields the asker does not hold the action for in the scope the handler acts on. groundwork also puts groundwork-access's `device-sign-ins-table` with its own tables (silent: a device waiting to be signed in asks again by itself).

**Why:** what a member may see inside a record (a customer's phone in an order) is the app's to say, once, as data; enforcing it on every answer is groundwork-access's. Required, like every other key: an app with nothing to hide writes `{}`.

**Instead of:**
- **each handler leaves the fields out itself:** the same rule written in every handler, and forgotten in the next one
