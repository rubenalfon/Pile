# Changelog

All notable changes to Pile are documented in this file.

The format is inspired by [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/).

## [1.2.12] - 2026-12-27

### Fixed

- Fixed a crash loop on startup when a document ended up with a corrupted or
  empty JSON field (e.g. an empty `details` value left behind by an interrupted
  save or import). The SQLDelight column adapters now log a warning and return
  safe fallbacks instead of throwing, so the library stays accessible and the
  affected row is repaired the next time the document is saved.

### Added

- Added staggered entrance animations to screens and document detail views.
- Unit tests covering the defensive column adapters (encode/decode round trips,
  malformed input, and fallback re-encoding).