<div align="center">
  <img src="docs/logo.png" width="216" alt="UmbralLogin logo">
  <h1>UmbralLogin</h1>
  <p><strong>Guest login before world load. Verified premium sessions go straight in.</strong></p>
  <p>
    <img alt="Beta 2.0.0-beta.2" src="https://img.shields.io/badge/2.0.0--beta.2-beta-9333ea">
    <img alt="Paper 1.21.11" src="https://img.shields.io/badge/Paper-1.21.11-2563eb">
    <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ea580c">
  </p>
  <p><a href="https://github.com/AlexPyD/UmbralLogin/releases/tag/v2.0.0-beta.2">Download beta</a> · <a href="#quick-start">Quick start</a> · <a href="#languages">Languages</a> · <a href="#build-and-test">Build &amp; test</a></p>
</div>

<p align="center"><img src="docs/login.png" width="880" alt="Native Minecraft sign-in dialog before the world loads, with a password field and a Sign in button."></p>

## What players see

| Connection | Before the world loads | On entry |
| --- | --- | --- |
| Verified Minecraft account | The session is checked with Minecraft. | A green **Automatically signed in (Premium)** title fades after about 1.5 seconds. |
| First-time guest | Create and confirm a local password. | The world loads after registration. |
| Returning guest | Enter the local password on every connection. | The world loads after sign-in. |
| Official name with an invalid session | Access is denied. | — |

## Quick start

1. Use **Paper 1.21.11 build 132** and **Java 21**. Stop the server and place `UmbralLogin.jar` in `plugins/`.
2. Keep `online-mode=true` in `server.properties`. Keep proxy forwarding disabled and connect directly to Paper.
3. Restart the server. UmbralLogin creates its configuration under `plugins/UmbralLogin/`.

> [!IMPORTANT]
> This is a **beta** for the listed Paper build. UmbralLogin integrates with Paper's login internals to admit authenticated guests on the same socket while the server-wide online setting remains enabled. Test updates before deploying to another build.

## Languages

Edit `plugins/UmbralLogin/config.yml` and restart:

```yaml
language: en         # en, es, pt, fr
premium-notice: true # Set to false to hide the green premium title
```

| Code | Language |
| --- | --- |
| `en` | English (default) |
| `es` | Español |
| `pt` | Português |
| `fr` | Français |

## Local accounts

The guest dialog expires after 75 seconds. Use a unique 10–96 character server password. Minecraft displays the field as plain text while typing, and the connection is encrypted before the form opens. The SQLite database stores salted PBKDF2-HMAC-SHA256 hashes with 600,000 iterations. Five incorrect attempts of valid length lock the account for one minute.

Upgrading from **AntesDelMundo**? With Paper stopped, replace the previous JAR and preserve the database. UmbralLogin detects an existing `plugins/AntesDelMundo/cuentas.db`. If both data folders contain a database, choose the intended one before opening the server. Guest UUIDs are derived from lowercased names and can differ from other offline-mode setups.

## Build and test

On Windows with PowerShell 7.3 or later, pass a JDK 21 and an initialized Paper 1.21.11 build 132 directory containing `libraries/` and `versions/`:

```powershell
./compilar.ps1 -Servidor C:\Minecraft\Paper -Jdk C:\Java\jdk-21 -Probar
```

The build produces `UmbralLogin.jar` in the project root. With online mode and secure profiles enabled, local integration tests covered the configuration-phase prompt, registration, incorrect passwords, and successful guest reconnection. A connection claiming an official name without a valid Minecraft session was rejected. The database test checks persistence, duplicate registration, case-insensitive lookup, and lockout.
