"""Contractele pentru „Când pot fi anunțat” (disponibilitatea) și pentru ora oamenilor de sprijin.

Fișier separat de `contracts.py` (deja peste limită); aceeași bază `Model` (extra="forbid").
Oglinda Android: `core/model/AvailabilityContracts.kt`.
"""

from __future__ import annotations

from datetime import datetime

from app.contracts import Model, MyFamilyResponse, PersonRef


class AvailabilityUpdate(Model):
    """`PUT /me/availability`. Orele `HH:MM` (ora locală din `time_zone`): ambele sau niciuna.

    Formatul se verifică în `family/availability.py`, ca erorile 422 să aibă mesaj în română.
    """

    time_zone: str
    quiet_from: str | None = None
    quiet_to: str | None = None


class AvailabilityOut(Model):
    """`GET`/`PUT /me/availability`. `configured=false`: încă nesetat; `time_zone` e fusul familiei."""

    time_zone: str
    quiet_from: str | None = None
    quiet_to: str | None = None
    configured: bool
    local_time: str  # "HH:MM", acum, în fusul ales
    quiet_now: bool
    updated_at: datetime | None = None


class HelperRef(PersonRef):
    """Un om de sprijin din `GET /me/family`, cu ora la el și dacă e acum în orele lui de liniște.

    Adăugare compatibilă: `id` și `display_name` rămân, câmpurile noi sunt opționale. Fusul exact
    și orele de liniște nu pleacă la nimeni altcineva.
    """

    local_time: str | None = None
    quiet_now: bool | None = None


class MyFamilyWithTimes(MyFamilyResponse):
    """`GET /me/family`: ca `MyFamilyResponse`, cu `helpers` de tip `HelperRef`."""

    helpers: list[HelperRef]
