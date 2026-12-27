# TrailBridge

Android-приложение (`android/`) и приложение Garmin Connect IQ (`watch/`): офлайн-карты и треки с телефона на часах. Публичный репозиторий, лицензия MIT.

## Где что

- Сборка и поддерживаемые часы — `README.md`; проверки и порядок добавления часов — `docs/testing.md`.
- `tools/devices.json` — перечень часов; он должен совпадать с `watch/manifest.xml`.

## Проверка

- Перечень часов и пакет: `python tools/check_devices.py`.
- Android: `./android/gradlew.bat -p android :app:testDebugUnitTest :app:lintDebug -PtrailSimulator=false`.
- Часы: `./tools/build.ps1 -SigningKey <ключ.der>` (нужен Connect IQ SDK), затем `tools/smoke.ps1`.

## Правила

- Всё в этом репозитории видно всем: без ключей подписи, личных треков, координат, локальных путей и сведений о чужой инфраструктуре.
- Формат обмена между телефоном и часами менять сразу с обеих сторон.
- `README.md` и `README.en.md` обновлять вместе.
- Память часов ограничена: после изменений в `watch/` проверять размер пакета для самых слабых моделей.

<!-- BEGIN MANAGED: PROJECT AGENT INDEX v2 -->
## Project agent configuration

`AGENTS.md` is the only project agent entrypoint. Keep project-owned instructions outside
this managed block. Supporting references live under `.agents/`:

- Read `.agents/rules/project-context.md` when architecture or project-specific boundaries matter.
- For coding or Git conventions, read the applicable `.agents/rules/core-standards.md` or `.agents/rules/git-standards.md`. They point to project-root `CODING_STANDARDS.md`, or to the shared file beside global `AGENTS.md`, `GEMINI.md` or `CLAUDE.md` when project guidance is absent.
- For a connected Supabase project with a profile at `.agents/supabase/supabase.project.toml`, read that profile, `.agents/supabase/PROJECT_SUPABASE_CONTEXT.md`, and `.agents/supabase/SUPABASE_AGENT_RULES.md`; choose the relevant playbook.
  Before reasoning about shared database objects or access, consult `.agents/supabase/SUPABASE_PLATFORM_CONTEXT.md` and relevant metadata in `.agents/supabase/SUPABASE_PLATFORM_CATALOG.json`. Never invent missing objects.
  After changes to platform integration, schema, access controls, migrations, or kit configuration, run the platform wrapper in `.agents/supabase/scripts/`. Report relevant impacts and verified results; local checks do not prove deployment.

Read only references needed for the task. Installer-managed files are replaced on update. Project-owned context, profiles, exceptions, change requests, and catalog snapshots are preserved; unchanged known seeds may be upgraded.
<!-- END MANAGED: PROJECT AGENT INDEX v2 -->
