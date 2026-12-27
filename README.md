# Member data collection: backend

Spring Boot API with a Postgres database. There is no login: anyone with the address can read and add data.

| Endpoint | What it does |
| --- | --- |
| `GET /api/assemblies` | Lists the assemblies |
| `POST /api/assemblies` | Adds one: `{"name": "..."}` |
| `PUT /api/assemblies/{id}` | Renames one: `{"name": "..."}`. Its members stay linked |
| `POST /api/submissions` | Saves one member: `{"id": "<uuid>", "assemblyId": 1, "data": {...}}` |
| `GET /api/assemblies/{id}/submissions` | Lists the members of one assembly |
| `GET /api/assemblies/{id}/members?search=ama` | Finds up to 20 members by name |
| `GET /api/submissions/{id}` | Opens one member: `{id, assemblyId, version, data}` |
| `PUT /api/submissions/{id}` | Replaces a member's answers: `{"version": 1, "data": {...}}`. 409 if someone else changed them first |
| `PUT /api/submissions/{id}/assembly` | Moves a member to another assembly: `{"from": 1, "to": 2}` |
| `POST /api/assemblies/{id}/import` | Adds up to 1000 members: `{"rows": [{"id": "<uuid>", "data": {...}}]}`. Saves all or none, and skips ids already saved |
| `GET /api/duplicates` | Lists groups with the same name and birth date in one assembly that the admin has not decided on yet. `?all=true` adds the ones already kept |
| `POST /api/duplicates/resolve` | Keeps some and removes the rest: `{"keep": [{"id", "version"}], "remove": [...]}` |

Typed-in answers such as names, hometown and occupation are saved in all caps. Dropdown choices, dates, phone and email are not changed.

Removed duplicates are copied to the `removed_members` table first, so a mistake can be undone.

The field names in `data` are in `MemberField.java`, and the tables are in `schema.sql`, which runs at startup.

Settings: `DB_URL` (a `jdbc:postgresql://` address), `DB_USER`, `DB_PASSWORD`, `ALLOWED_ORIGINS` and `PORT`.
Running the app or its test needs a Postgres database.
