# AGENTS — Euristic

## Branch: HANYA dua (perintah user 2026-12-29)

Repo ini hanya boleh punya **2 branch**:

- **`nightly`** — branch kerja. Semua fitur/fix/preview dikerjakan dan di-push ke sini.
- **`main`** — branch rilis. Hanya menerima merge dari `nightly` saat rilis.

**Jangan membuat branch lain** (tidak ada `feat/*`, `fix/*`, `ci/*`, `verify/*`, dst.).
Worker yang bekerja paralel memakai worktree terpisah dari `nightly` yang sama,
lalu commit + push ke `nightly` (pull/rebase dulu bila tertinggal).
