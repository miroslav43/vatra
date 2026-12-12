"""Tabelul `dns_tokens`: tokenurile DNS-ului de familie (DoH), câte unul activ pe om.

Serverul păstrează doar HMAC-ul tokenului (ca la `devices`). Tabelul nu are nicio legătură cu
cererile DNS: nimic despre ce s-a întrebat nu se scrie nicăieri. Importat la finalul `app/db.py`,
ca `create_all` și `seed --reset` să-l vadă.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import ForeignKey, Index, String, text
from sqlalchemy.orm import Mapped, mapped_column

from app.db import ID_LENGTH, TOKEN_HASH_LENGTH, Base, utcnow


class DnsToken(Base):
    __tablename__ = "dns_tokens"
    __table_args__ = (
        # Un singur token activ pe om, apărat și de bază (nu doar de cod).
        Index(
            "uq_dns_tokens_active_member",
            "member_id",
            unique=True,
            postgresql_where=text("revoked_at IS NULL"),
        ),
    )

    id: Mapped[str] = mapped_column(String(ID_LENGTH), primary_key=True)
    member_id: Mapped[str] = mapped_column(
        String(ID_LENGTH), ForeignKey("members.id", ondelete="CASCADE"), index=True
    )
    token_hash: Mapped[str] = mapped_column(String(TOKEN_HASH_LENGTH), unique=True)
    created_at: Mapped[datetime] = mapped_column(default=utcnow)
    revoked_at: Mapped[datetime | None]
