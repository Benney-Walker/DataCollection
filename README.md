# Member data collection: backend

Spring Boot API with a Postgres database. There is no login: anyone with the address can read and add data.

| Endpoint | What it does |
| --- | --- |
| `GET /api/assemblies` | Lists the assemblies |
| `POST /api/assemblies` | Adds one: `{"name": "..."}` |
| `PUT /api/assemblies/{id}` | Renames one: `{"name": "..."}`. Its members stay linked |
| `POST /api/submissions` | Saves one member: `{"id": "<uuid>", "assemblyId": 1, "data": {...}}` |
| `GET /api/assemblies/{id}/submissions` | Lists the members of one assembly |

Typed-in answers such as names, hometown and occupation are saved in all caps. Dropdown choices, dates, phone and email are not changed.

The field names in `data` are in `MemberField.java`, and the tables are in `schema.sql`, which runs at startup.

Settings: `DB_URL` (a `jdbc:postgresql://` address), `DB_USER`, `DB_PASSWORD`, `ALLOWED_ORIGINS` and `PORT`.
Running the app or its test needs a Postgres database.
