"""Mobile Webhooks Router for Titanes Portfolio.

Automates bank expense and income registration triggered by Android automation tools
(e.g., MacroDroid, Tasker) via secure webhook endpoints.
Updates account balances, registers transactions in DuckDB and fixed_income.json,
and keeps the dual database in perfect sync.
"""

import json
import logging
import os
import re
import unicodedata
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from dotenv import load_dotenv
from fastapi import APIRouter, Header, HTTPException, Query, Request
from pydantic import BaseModel, Field

from routers.cash_flow import load_cash_flow_db, save_cash_flow_db
from routers.fixed_income import OWNER_ID, load_fixed_income_db, save_fixed_income_db

# Ensure environment variables are loaded
load_dotenv(Path(__file__).resolve().parent.parent / ".env")
load_dotenv(Path(__file__).resolve().parent.parent.parent / ".env")

logger = logging.getLogger("webhooks")
router = APIRouter()

# Timezone Colombia (UTC-5)
COLOMBIA_TZ = timezone(timedelta(hours=-5))

SUPABASE_URL = os.getenv("SUPABASE_URL", "https://ixnidzllqwbkexsrmgwz.supabase.co").rstrip("/")
SUPABASE_KEY = os.getenv(
    "SUPABASE_SERVICE_ROLE_KEY",
    os.getenv("SUPABASE_KEY", "sb_publishable_4Gbn-hZLX764m-gz-LAhRg_914uGNIR"),
)


def _push_to_supabase_rest(table: str, rows: list[dict[str, Any]]) -> bool:
    """Direct push to Supabase REST API with merge-duplicates resolution."""
    if not rows or not SUPABASE_URL or not SUPABASE_KEY:
        return False
    try:
        url = f"{SUPABASE_URL}/rest/v1/{table}"
        req = urllib.request.Request(
            url,
            data=json.dumps(rows).encode("utf-8"),
            headers={
                "apikey": SUPABASE_KEY,
                "Authorization": f"Bearer {SUPABASE_KEY}",
                "Content-Type": "application/json",
                "Prefer": "resolution=merge-duplicates",
            },
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=6) as resp:
            return resp.status in (200, 201)
    except Exception as e:
        logger.warning(f"[Webhook Supabase Sync] Failed to push to {table}: {e}")
        return False


def _patch_supabase_rest(table: str, query_filter: str, payload: dict[str, Any]) -> bool:
    """Direct PATCH to update existing record(s) in Supabase REST API."""
    if not payload or not SUPABASE_URL or not SUPABASE_KEY:
        return False
    try:
        url = f"{SUPABASE_URL}/rest/v1/{table}?{query_filter}"
        req = urllib.request.Request(
            url,
            data=json.dumps(payload).encode("utf-8"),
            headers={
                "apikey": SUPABASE_KEY,
                "Authorization": f"Bearer {SUPABASE_KEY}",
                "Content-Type": "application/json",
            },
            method="PATCH",
        )
        with urllib.request.urlopen(req, timeout=6) as resp:
            return resp.status in (200, 204)
    except Exception as e:
        logger.warning(f"[Webhook Supabase Patch] Failed to patch {table}: {e}")
        return False



def get_current_colombia_time() -> datetime:
    return datetime.now(COLOMBIA_TZ)


def normalize_text(text: str | None) -> str:
    """Normalize text removing accents, punctuation, and lowering for robust matching."""
    if not text:
        return ""
    text_str = str(text).lower().strip()
    return "".join(
        c for c in unicodedata.normalize("NFD", text_str)
        if unicodedata.category(c) != "Mn"
    )


def parse_cop_amount(val: Any) -> float:
    """Safely parse Colombian currency representations into positive float.

    Handles:
      - 35000 -> 35000.0
      - "$35.000" -> 35000.0 (Colombian thousand separator)
      - "1.250.000,50" -> 1250000.5
      - "$ 45,000" -> 45000.0
      - 45000.5 -> 45000.5
    """
    if isinstance(val, (int, float)):
        return abs(float(val))
    if not isinstance(val, str):
        return 0.0

    s = val.replace("$", "").replace("COP", "").replace("cop", "").strip()

    # Comma and dot both present: handle both European (1.250.000,50) and Anglo (8,667.00) formats
    if "," in s and "." in s:
        comma_idx = s.rfind(",")
        dot_idx = s.rfind(".")
        if dot_idx > comma_idx:
            # Anglo: 8,667.00 -> comma is thousands, dot is cents
            s = s.replace(",", "")
        else:
            # European/Latin: 1.250.000,50 -> dot is thousands, comma is cents
            s = s.replace(".", "").replace(",", ".")
    elif "," in s:
        parts = s.split(",")
        if len(parts) == 2 and len(parts[1]) in (1, 2):
            s = parts[0].replace(".", "") + "." + parts[1]
        else:
            s = s.replace(",", "")
    elif "." in s:
        parts = s.split(".")
        # If last part has 3 digits or there are multiple dots, it's thousands separator
        if len(parts[-1]) == 3 or len(parts) > 2:
            s = s.replace(".", "")

    cleaned = re.sub(r"[^\d.]", "", s)
    try:
        return abs(float(cleaned)) if cleaned else 0.0
    except ValueError:
        return 0.0


def verify_secret_auth(
    token: str | None = None,
    secret: str | None = None,
    x_webhook_secret: str | None = None,
    authorization: str | None = None,
) -> bool:
    """Verify webhook authentication against WEBHOOK_SECRET_KEY in environment."""
    expected_secret = os.getenv("WEBHOOK_SECRET_KEY", "titanes_sec_e8b919f4088a53e6b4d32091c6e1a4e2")
    if not expected_secret:
        logger.error("[Webhook Auth] WEBHOOK_SECRET_KEY is not defined in environment variables.")
        raise HTTPException(status_code=500, detail="Server configuration error: WEBHOOK_SECRET_KEY is missing.")

    candidate = None
    if x_webhook_secret:
        candidate = x_webhook_secret.strip()
    elif authorization:
        parts = authorization.strip().split()
        candidate = parts[-1] if len(parts) > 1 else parts[0]
    elif token:
        candidate = token.strip()
    elif secret:
        candidate = secret.strip()

    if not candidate or candidate != expected_secret.strip():
        logger.warning(f"[Webhook Auth] Unauthorized attempt. Received: '{candidate}'")
        raise HTTPException(
            status_code=401,
            detail="Unauthorized: Invalid or missing webhook authentication key.",
        )
    return True


# --- Models ---


class MobileTransactionPayload(BaseModel):
    entity: str = Field(..., description="Entity name or ID (e.g. 'Nu Colombia', 'Nu', 'RappiPay', 'Caja Social')")
    account: str = Field(..., description="Account or pocket name/id (e.g. 'acc_viaje', 'Viaje', 'Estudios', 'Principal')")
    amount: Any = Field(..., description="Amount (e.g. 45000, '$45.000', 35000.5)")
    description: str = Field(..., description="Commerce or transaction description (e.g. 'Éxito', 'Uber', 'D1')")
    type: str = Field("debit", description="Transaction type: 'debit' (gasto/compra) or 'credit' (ingreso/abono)")
    date: str | None = Field(None, description="Date in YYYY-MM-DD or ISO format. Defaults to current date in Colombia")
    category: str | None = Field(None, description="Optional category (e.g. 'Alimentación', 'Transporte')")
    time: str | None = Field(None, description="Transaction time in HH:MM or HH:MM:SS format")
    timestamp_ms: int | float | None = Field(None, description="Original notification capture timestamp in epoch milliseconds from Kpital Mobile")
    raw_text: str | None = Field(None, description="Raw notification body from Android for logging/audit")
    user_id: str | None = Field(None, description="Target user ID (defaults to OWNER_ID)")
    budget_item_id: str | None = Field(None, description="Budget Item / Rubro ID (e.g. 'need_groceries', 'wealth_emergency')")
    budget_item_name: str | None = Field(None, description="Budget Item / Rubro Name (e.g. 'Alimentación & Supermercado')")
    budget_item_type: str | None = Field(None, description="Pillar Type: 'wealth', 'needs', 'wants'")


# --- Resolution Helpers ---


def resolve_entity(db: dict[str, Any], entity_query: str) -> dict[str, Any]:
    """Finds an existing entity by ID or name (including common aliases), or auto-creates it."""
    eq_norm = normalize_text(entity_query)
    entities = db.get("entities", [])

    # Common aliases mapping
    alias_map = {
        "nu": "Nu Colombia",
        "nubank": "Nu Colombia",
        "cuenta nu": "Nu Colombia",
        "tarjeta nu": "Nu Colombia",
        "entidad bancaria": "Nu Colombia",
        "entidad bancaria co": "Nu Colombia",
        "entidad": "Nu Colombia",
        "banco": "Nu Colombia",
        "rappi": "RappiPay",
        "rappipay": "RappiPay",
        "rappicuenta": "RappiPay",
        "davivienda rappi": "RappiPay",
        "finandina": "Finandina",
        "banco finandina": "Finandina",
        "caja social": "Banco Caja Social",
        "banco caja social": "Banco Caja Social",
        "bcs": "Banco Caja Social",
        "plenti": "Plenti (Ahorros)",
        "pibank": "Pibank",
        "lulo": "Lulo Bank",
        "lulo bank": "Lulo Bank",
        "google wallet": "Google Wallet",
        "billetera de google": "Google Wallet",
        "google pay": "Google Wallet",
        "gpay": "Google Wallet",
        "nequi": "Nequi",
        "nequi colombia": "Nequi",
        "bancolombia nequi": "Nequi",
        "daviplata": "Daviplata",
        "davi plata": "Daviplata",
        "davivienda daviplata": "Daviplata",
    }

    resolved_name = alias_map.get(eq_norm, entity_query.strip())
    resolved_norm = normalize_text(resolved_name)

    # 1. Search exact ID or normalized name
    for e in entities:
        if normalize_text(e.get("id")) == eq_norm or normalize_text(e.get("name")) == resolved_norm:
            return e

    # 2. Substring matching
    for e in entities:
        e_norm = normalize_text(e.get("name"))
        if resolved_norm in e_norm or e_norm in resolved_norm:
            return e

    # 2b. Never create generic dummy entities (e.g. "Entidad Bancaria", "Banco", "Entidad", "")
    if any(g in resolved_norm for g in ["entidad bancaria", "entidad", "banco", "bank", "desconocid"]) or len(resolved_norm) < 3:
        nu_ent = next((e for e in entities if "nu" in normalize_text(e.get("name"))), None)
        if nu_ent:
            logger.warning(f"[Webhook] Generic entity query '{entity_query}' mapped to main entity '{nu_ent.get('name')}'")
            return nu_ent

    # 3. Not found -> auto-create new entity so expense is never discarded
    clean_id_suffix = re.sub(r"[^a-z0-9]", "", resolved_norm)[:12] or "bank"
    new_entity_id = f"ent_{clean_id_suffix}_{uuid.uuid4().hex[:4]}"

    # Preset entity visuals
    entity_presets = {
        "Nequi": {"color": "#20002c", "icon": "🟣"},
        "Daviplata": {"color": "#ed1c24", "icon": "📲"},
        "RappiPay": {"color": "#ff441f", "icon": "🧡"},
        "Nu Colombia": {"color": "#820ad1", "icon": "💜"},
        "Banco Caja Social": {"color": "#0055b8", "icon": "🏛️"},
        "Finandina": {"color": "#d10a5a", "icon": "💜"},
        "Plenti (Ahorros)": {"color": "#7c3aed", "icon": "🟣"},
    }
    preset = entity_presets.get(resolved_name, {"color": "#3b82f6", "icon": "🏦"})

    new_entity = {
        "id": new_entity_id,
        "name": resolved_name,
        "country": "🇨🇴",
        "color": preset["color"],
        "icon": preset["icon"],
        "createdAt": get_current_colombia_time().isoformat(),
    }
    entities.append(new_entity)
    db["entities"] = entities
    logger.info(f"[Webhook] Auto-created new entity: {new_entity}")
    return new_entity


def clean_account_query(query: str | None) -> str:
    """Robustly cleans account query from dialog strings, stripping emojis, bank prefixes, and trailing balance/cupo notes."""
    if not query:
        return ""
    s = str(query).strip()
    # 1. Strip common leading emojis, icons, and stray punctuation (e.g. ⭐, 💳, 📦, ❌, ,, ), .)
    s = re.sub(r"^[\W_]+", "", s).strip()
    # 2. Remove trailing parenthetical balances, limits, or cupo notes
    # (e.g. '(Cupo libre: $470,300)', '($1,475,511)', '($0)', '($296,484)')
    s = re.sub(r"\s*\([^)]*(?:\$|\d|cupo|saldo)[^)]*\)\s*$", "", s, flags=re.IGNORECASE).strip()
    # Strip any trailing orphan closing parentheses, brackets or commas left from chopped string
    s = re.sub(r"[\)\],]+$", "", s).strip()
    # 3. Strip bank prefix like 'Nu - Cajita' or 'Nu: Cajita' safely without corrupting interior colons
    if " - " in s:
        parts = s.split(" - ", 1)
        if len(parts) > 1 and len(parts[1].strip()) > 1:
            s = parts[1].strip()
    elif re.match(r"^[A-Za-z0-9\s]+:\s+", s):
        s = re.sub(r"^[A-Za-z0-9\s]+:\s+", "", s).strip()
    return s.strip()


def resolve_account(db: dict[str, Any], entity: dict[str, Any], account_query: str) -> dict[str, Any]:
    """Finds an existing account/pocket belonging to the entity or globally, or auto-creates it."""
    cleaned_query = clean_account_query(account_query)
    aq_norm = normalize_text(cleaned_query)
    accounts = db.get("accounts", [])
    entity_id = entity.get("id")

    # Filter candidate accounts for this entity first
    candidate_accounts = [a for a in accounts if a.get("entityId") == entity_id]

    # 0. Check if account_query is a numeric index from dialog (e.g. "1", "2", "3")
    if cleaned_query.isdigit():
        idx = int(cleaned_query)
        if idx == 1:
            for a in candidate_accounts:
                if any(k in normalize_text(a.get("name")) for k in ["nomina", "principal", "ahorros"]):
                    return a
            # Will be auto-created below as Cuenta Nómina / Principal
            cleaned_query = "Cuenta Nómina / Principal"
            aq_norm = normalize_text(cleaned_query)
        else:
            pockets = [
                a for a in candidate_accounts
                if not any(k in normalize_text(a.get("name")) for k in ["nomina", "principal", "ahorros"])
            ]
            pocket_idx = idx - 2
            if 0 <= pocket_idx < len(pockets):
                return pockets[pocket_idx]

    # 1. Check exact ID match in entity accounts
    for a in candidate_accounts:
        if a.get("id") == account_query or a.get("id") == cleaned_query:
            return a

    # 2. Check exact name match in entity accounts
    for a in candidate_accounts:
        if normalize_text(a.get("name")) == aq_norm:
            return a

    # 3. Check substring match in entity accounts (e.g. "viaje" in "Cajita Viaje")
    for a in candidate_accounts:
        a_norm = normalize_text(a.get("name"))
        if aq_norm in a_norm or a_norm in aq_norm:
            return a

    # 4. Check if requesting salary / principal account
    is_main_account = any(k in aq_norm for k in ["principal", "nomina", "ahorros", "cuenta"])
    if is_main_account:
        for a in candidate_accounts:
            if any(k in normalize_text(a.get("name")) for k in ["nomina", "principal", "ahorros"]):
                return a

    # 5. Fallback search across all accounts if entity filter was too strict
    for a in accounts:
        if a.get("id") == account_query or normalize_text(a.get("name")) == aq_norm:
            return a

    # 6. Account not found -> Guard against invalid / fragmented / junk names or Credit Card names
    letters_only = re.sub(r"[^A-Za-z0-9áéíóúÁÉÍÓÚñÑ]", "", cleaned_query)
    is_credit_card_query = any(
        k in aq_norm for k in ["tarjeta", "mastercard", "visa", "rappicard", "credito", "3887", "0681"]
    )
    is_invalid_name = (
        is_credit_card_query
        or len(letters_only) < 3
        or cleaned_query.startswith((",", ")", ".", "-", "_"))
        or cleaned_query.endswith(")")
        or bool(re.match(r"^\d+$", letters_only))  # pure digits without a name
    )

    if is_invalid_name:
        # Fallback to main / payroll account instead of auto-creating a junk or credit-card pocket in fi_accounts
        for a in candidate_accounts:
            if any(k in normalize_text(a.get("name")) for k in ["nomina", "principal", "ahorros", "debito"]):
                logger.warning(f"[Webhook] Non-savings/invalid account query '{account_query}' -> falling back to main account '{a.get('name')}'")
                return a
        if candidate_accounts:
            return candidate_accounts[0]

    # 7. Auto-create legitimate new account under this entity
    is_digital_wallet = any(w in normalize_text(entity.get("name", "")) for w in ["nequi", "daviplata"])
    account_cat = "digital_wallet" if is_digital_wallet else ("payroll" if is_main_account else "high_yield")
    acc_type = "wallet" if is_digital_wallet else ("savings" if is_main_account else "pocket")
    default_rate = 0.0 if is_digital_wallet else 12.0

    if "nequi" in normalize_text(entity.get("name", "")):
        clean_name = "Disponible Nequi"
    elif "daviplata" in normalize_text(entity.get("name", "")):
        clean_name = "Daviplata Principal"
    elif is_main_account:
        clean_name = "Cuenta Nómina / Principal"
    else:
        clean_name = cleaned_query or "Bolsillo"

    new_acc_id = f"acc_{re.sub(r'[^a-z0-9]', '', aq_norm)[:10]}_{uuid.uuid4().hex[:4]}"
    new_account = {
        "id": new_acc_id,
        "entityId": entity_id,
        "name": clean_name,
        "type": acc_type,
        "accountCategory": account_cat,
        "syncType": "api",
        "currency": "COP",
        "balance": 0.0,
        "interestRateEA": default_rate,
        "isTaxExemptGMF": True,
        "rateHistory": [
            {
                "date": get_current_colombia_time().strftime("%Y-%m-%d"),
                "rateEA": default_rate,
            }
        ],
        "createdAt": get_current_colombia_time().isoformat(),
    }
    accounts.append(new_account)
    db["accounts"] = accounts
    logger.info(f"[Webhook] Auto-created new account: {new_account}")
    return new_account


# --- Endpoints ---


@router.get("/health")
def webhook_health(
    token: str | None = Query(None),
    secret: str | None = Query(None),
    x_webhook_secret: str | None = Header(None, alias="X-Webhook-Secret"),
    authorization: str | None = Header(None),
):
    """Healthcheck endpoint to verify endpoint status and authentication from mobile."""
    verify_secret_auth(token, secret, x_webhook_secret, authorization)
    now_col = get_current_colombia_time()
    return {
        "status": "healthy",
        "service": "Titanes Portfolio Mobile Webhooks",
        "server_time_colombia": now_col.isoformat(),
    }


@router.get("/mobile-accounts")
def list_mobile_accounts(
    token: str | None = Query(None),
    secret: str | None = Query(None),
    x_webhook_secret: str | None = Header(None, alias="X-Webhook-Secret"),
    authorization: str | None = Header(None),
    user_id: str | None = Query(None),
):
    """Returns available entities and their pockets/accounts with balances.

    Ideal for setting up MacroDroid variables and interactive dialog options.
    """
    verify_secret_auth(token, secret, x_webhook_secret, authorization)
    effective_uid = user_id or OWNER_ID
    db = load_fixed_income_db(effective_uid)

    entities = db.get("entities", [])
    accounts = db.get("accounts", [])

    grouped = []
    for ent in entities:
        ent_accounts = [
            {
                "id": acc.get("id"),
                "name": acc.get("name"),
                "type": acc.get("type", "savings"),
                "accountCategory": acc.get("accountCategory", "high_yield"),
                "syncType": acc.get("syncType", "api"),
                "balance": acc.get("balance", 0.0),
                "currency": acc.get("currency", "COP"),
            }
            for acc in accounts
            if acc.get("entityId") == ent.get("id")
        ]
        grouped.append({
            "id": ent.get("id"),
            "name": ent.get("name"),
            "country": ent.get("country", "🇨🇴"),
            "icon": ent.get("icon", "🏦"),
            "accounts": ent_accounts,
        })

    return {
        "success": True,
        "total_entities": len(entities),
        "total_accounts": len(accounts),
        "entities": grouped,
    }


@router.get("/mobile-budget-items")
def get_mobile_budget_items(
    token: str | None = Query(None),
    secret: str | None = Query(None),
    x_webhook_secret: str | None = Header(None, alias="X-Webhook-Secret"),
    authorization: str | None = Header(None),
    user_id: str | None = Query(None),
):
    """Returns available Cash Flow budget items (rubros) categorized by pillar (wealth, needs, wants)."""
    verify_secret_auth(token, secret, x_webhook_secret, authorization)
    effective_uid = user_id or OWNER_ID
    cf = load_cash_flow_db(effective_uid)

    wealth_items = cf.get("wealth", [])
    needs_items = cf.get("needs", [])
    wants_items = cf.get("wants", [])

    wants_out = [
        {
            "id": str(w.get("id")),
            "name": str(w.get("name")),
            "icon": w.get("icon") or "🍷",
            "pillar": "wants",
            "monthly": float(w.get("amount", 0.0) or 0.0),
        }
        for w in wants_items
    ]
    if not any(w["id"] == "want_gastos_hormiga" or "hormiga" in w["name"].lower() for w in wants_out):
        wants_out.insert(
            0,
            {
                "id": "want_gastos_hormiga",
                "name": "Gastos Hormiga",
                "icon": "🐜",
                "pillar": "wants",
                "monthly": 0.0,
            },
        )

    return {
        "success": True,
        "wealth": [
            {
                "id": str(w.get("id")),
                "name": str(w.get("name")),
                "icon": w.get("icon") or "🛡️",
                "pillar": "wealth",
                "monthly": float(w.get("monthlyContribution", 0.0) or 0.0),
            }
            for w in wealth_items
        ],
        "needs": [
            {
                "id": str(n.get("id")),
                "name": str(n.get("name")),
                "icon": n.get("icon") or "💡",
                "pillar": "needs",
                "monthly": float(n.get("amount", 0.0) or 0.0),
            }
            for n in needs_items
        ],
        "wants": wants_out,
    }


@router.get("/mobile-pockets")
def get_mobile_pockets(
    bank: str | None = Query(None, description="Bank or entity name (Nu, Rappi, Caja Social, Google Wallet, etc.)"),
    tx_type: str = Query("debit", description="Transaction type: 'debit' (gasto) or 'credit' (ingreso)"),
    token: str | None = Query(None),
    secret: str | None = Query(None),
    x_webhook_secret: str | None = Header(None, alias="X-Webhook-Secret"),
    authorization: str | None = Header(None),
    user_id: str | None = Query(None),
):
    """Dynamically returns available accounts and pockets formatted for MacroDroid interactive dialogs.

    - Prioritizes 'Cuenta Nómina / Principal'
    - Follows with active savings pockets (Cajitas) with live balances
    - Provides ready-to-use array ('pockets') and CSV string ('pockets_csv')
    """
    verify_secret_auth(token, secret, x_webhook_secret, authorization)
    effective_uid = user_id or OWNER_ID
    db = load_fixed_income_db(effective_uid)

    entities = db.get("entities", [])
    accounts = db.get("accounts", [])

    is_all_banks = not bank or normalize_text(bank) in (
        "all", "todas", "todos", "google wallet", "billetera de google", "google pay", "gpay"
    )

    if not is_all_banks:
        matched_entity = resolve_entity(db, bank)
        ent_id = matched_entity.get("id")
        ent_accounts = [a for a in accounts if a.get("entityId") == ent_id]

        # Prioritize Nómina / Principal / Wallet disponible
        principal_acc = next(
            (a for a in ent_accounts if any(k in normalize_text(a.get("name")) for k in ["nomina", "principal", "ahorros", "disponible", "debito"]) or a.get("accountCategory") in ["payroll", "digital_wallet"]),
            None
        )

        pockets_list = []
        clean_names = []

        ent_clean_name = matched_entity.get("name", "")
        if "nu" in normalize_text(ent_clean_name):
            default_main_label = "Cuenta Nu Débito (Nómina)"
        elif "rappi" in normalize_text(ent_clean_name):
            default_main_label = "Cuenta RappiPay (Principal)"
        elif "nequi" in normalize_text(ent_clean_name):
            default_main_label = "Disponible Nequi"
        elif "daviplata" in normalize_text(ent_clean_name):
            default_main_label = "Daviplata Principal"
        elif "finandina" in normalize_text(ent_clean_name):
            default_main_label = "Cuenta Finandina (Principal)"
        else:
            default_main_label = f"Cuenta {ent_clean_name} (Principal)"

        def _fmt_money_cop(v: float) -> str:
            return f"${int(v):_}".replace("_", ".")

        # 1. Main / Salary account first
        if principal_acc:
            pockets_list.append(f"⭐ {principal_acc['name']} ({_fmt_money_cop(principal_acc.get('balance', 0))})")
            clean_names.append(principal_acc["name"])
        else:
            pockets_list.append(f"⭐ {default_main_label} ($0)")
            clean_names.append(default_main_label)

        # 2. Credit Cards belonging to this entity or matched bank (ej. Tarjeta Nu Crédito 3887)
        try:
            cf_db = load_cash_flow_db(effective_uid)
            credit_cards = cf_db.get("creditCards", [])
            for c in credit_cards:
                c_name_norm = normalize_text(c.get("name", ""))
                c_id_norm = normalize_text(c.get("id", ""))
                is_match = (
                    ("nu" in normalize_text(ent_clean_name) and ("nu" in c_name_norm or "nu" in c_id_norm)) or
                    ("rappi" in normalize_text(ent_clean_name) and ("rappi" in c_name_norm or "rappi" in c_id_norm)) or
                    ent_clean_name.lower() in c_name_norm
                )
                if is_match:
                    tot_lim = float(c.get("totalLimit", 0))
                    used_lim = float(c.get("usedLimit", 0))
                    avail_lim = max(0.0, tot_lim - used_lim)
                    pockets_list.append(f"💳 {c['name']} (Cupo libre: {_fmt_money_cop(avail_lim)})")
                    clean_names.append(c["name"])
        except Exception as err:
            logger.warning(f"[Webhook] Error adding credit cards to pockets: {err}")

        # 3. Pockets (Cajitas)
        for a in ent_accounts:
            if principal_acc and a.get("id") == principal_acc.get("id"):
                continue
            bal = a.get("balance", 0.0)
            pockets_list.append(f"📦 {a['name']} ({_fmt_money_cop(bal)})")
            clean_names.append(a["name"])

        # 4. Cancel / Ignore option
        pockets_list.append("❌ Ignorar / Cancelar")
        clean_names.append("Ignorar / Cancelar")

        return {
            "success": True,
            "entity": {
                "id": matched_entity.get("id"),
                "name": matched_entity.get("name"),
            },
            "tx_type": tx_type,
            "pockets": pockets_list,
            "pocket_names": clean_names,
            "pockets_csv": ",".join(clean_names),
            "pockets_pipe": "|".join(clean_names),
            "pockets_labels_pipe": "|".join(pockets_list),
        }

    # All banks / Google Wallet fallback
    def _fmt_money_cop_all(v: float) -> str:
        return f"${int(v):_}".replace("_", ".")

    all_pockets = []
    all_names = []

    # Include credit cards in global list
    try:
        cf_db = load_cash_flow_db(effective_uid)
        for c in cf_db.get("creditCards", []):
            tot_lim = float(c.get("totalLimit", 0))
            used_lim = float(c.get("usedLimit", 0))
            avail_lim = max(0.0, tot_lim - used_lim)
            all_pockets.append(f"💳 {c['name']} (Cupo libre: {_fmt_money_cop_all(avail_lim)})")
            all_names.append(c["name"])
    except Exception as err:
        logger.warning(f"[Webhook] Error adding credit cards to all_pockets: {err}")

    for ent in entities:
        short_bank = ent.get("name", "").replace("Colombia", "").replace("(Ahorros)", "").strip()
        ent_accs = [a for a in accounts if a.get("entityId") == ent.get("id")]
        for a in ent_accs:
            bal = a.get("balance", 0.0)
            all_pockets.append(f"{short_bank}: {a['name']} ({_fmt_money_cop_all(bal)})")
            all_names.append(f"{short_bank} - {a['name']}")

    all_pockets.append("❌ Ignorar / Cancelar")
    all_names.append("Ignorar / Cancelar")

    return {
        "success": True,
        "entity": {
            "id": "all",
            "name": "Billetera de Google / Múltiples Bancos",
        },
        "tx_type": tx_type,
        "pockets": all_pockets,
        "pocket_names": all_names,
        "pockets_csv": ",".join(all_names),
        "pockets_pipe": "|".join(all_names),
        "pockets_labels_pipe": "|".join(all_pockets),
    }


@router.post("/mobile-transaction")
def register_mobile_transaction(
    payload: MobileTransactionPayload,
    request: Request,
    token: str | None = Query(None),
    secret: str | None = Query(None),
    x_webhook_secret: str | None = Header(None, alias="X-Webhook-Secret"),
    authorization: str | None = Header(None),
):
    """Register mobile bank transaction from Android automation (MacroDroid).

    - Authenticated via WEBHOOK_SECRET_KEY
    - Deducts (or increases) account balance
    - Appends transaction to DuckDB, PostgreSQL, and JSON
    """
    verify_secret_auth(token, secret, x_webhook_secret, authorization)

    effective_uid = payload.user_id or OWNER_ID
    db = load_fixed_income_db(effective_uid)

    # 1. Parse amount
    amount_val = parse_cop_amount(payload.amount)
    # Check if raw_text has a significantly higher amount (e.g. truncated "COP24,845.00" -> 24.84 or "te envió 8000" -> 800)
    if payload.raw_text and 0 < amount_val < 1000:
        m_raw_amt = re.search(
            r"(?:COP|\$|por\s+|te\s+envi[oó]\s+|te\s+enviaron\s+|recibiste\s+|sacaste\s+)\s*\$?\s*([\d\.,]+)",
            payload.raw_text,
            re.IGNORECASE,
        )
        if m_raw_amt:
            candidate_amt = parse_cop_amount(m_raw_amt.group(1))
            if candidate_amt >= 1000 and candidate_amt > amount_val:
                logger.info(f"[Webhook] Rescuing truncated amount {amount_val} -> {candidate_amt} from raw_text '{payload.raw_text}'")
                amount_val = candidate_amt

    if amount_val <= 0:
        raise HTTPException(
            status_code=400,
            detail=f"Monto inválido o no detectable: '{payload.amount}'",
        )

    # 2. Determine transaction type (debit vs credit) with smart keyword detection
    norm_type = normalize_text(payload.type)
    search_context = f"{payload.description} {payload.raw_text or ''}".lower()

    # Phrases that unmistakably indicate incoming money (Credit / Consignación)
    unmistakable_credit_phrases = [
        "te envio", "te envió", "te enviaron", "te transfirio", "te transfirió",
        "te transfirieron", "recibiste", "consignacion", "consignación",
        "abono de", "pasaplata", "te pasaron", "pago recibido"
    ]

    # Phrases that unmistakably indicate outgoing money (Debit / Gasto)
    unmistakable_debit_phrases = [
        "enviaste", "le enviaste", "pagaste", "compraste", "compra en", "retiro en"
    ]

    if any(k in search_context for k in unmistakable_credit_phrases):
        tx_type = "credit"
        signed_amount = amount_val
    elif any(k in search_context for k in unmistakable_debit_phrases):
        tx_type = "debit"
        signed_amount = -amount_val
    elif any(k in norm_type for k in ["debit", "gasto", "compra", "salida", "retiro"]):
        tx_type = "debit"
        signed_amount = -amount_val
    elif any(k in norm_type for k in ["credit", "ingreso", "abono", "entrada", "consignacion"]):
        tx_type = "credit"
        signed_amount = amount_val
    else:
        tx_type = "debit"
        signed_amount = -amount_val

    # 2b. Auto-correct entity only if NOT a destination bank mention (e.g. 'le enviaste a X en su cuenta de RAPPIPAY' is from Nu, NOT RappiPay!)
    is_destination_mention = any(
        phrase in search_context
        for phrase in ["en su cuenta de", "a la cuenta de", "hacia la cuenta", "le enviaste a", "cuenta destino"]
    )
    if not is_destination_mention:
        if any(k in search_context for k in ["rappicuenta", "rappipay", "rappi"]):
            if "rappi" not in normalize_text(payload.entity):
                logger.info(f"[Webhook] Auto-correcting entity from '{payload.entity}' to 'RappiPay' based on notification text.")
                payload.entity = "RappiPay"
        elif any(k in search_context for k in ["nubank", "cuenta nu", "tarjeta nu", " nu ", "con nu", "nu debit", "nu mastercard", "5639", "3887"]):
            if "nu" not in normalize_text(payload.entity):
                logger.info(f"[Webhook] Auto-correcting entity from '{payload.entity}' to 'Nu Colombia' based on notification text.")
                payload.entity = "Nu Colombia"
        elif any(k in search_context for k in ["finandina", "flexidigital"]):
            if "finandina" not in normalize_text(payload.entity):
                logger.info(f"[Webhook] Auto-correcting entity from '{payload.entity}' to 'Finandina' based on SMS text.")
                payload.entity = "Finandina"
        elif any(k in search_context for k in ["nequi"]):
            if "nequi" not in normalize_text(payload.entity):
                payload.entity = "Nequi"
        elif any(k in search_context for k in ["daviplata"]):
            if "daviplata" not in normalize_text(payload.entity):
                payload.entity = "Daviplata"
        elif any(k in search_context for k in ["caja social", "bcs"]):
            if "caja social" not in normalize_text(payload.entity):
                payload.entity = "Banco Caja Social"

    # If entity is generic or placeholder (Google Wallet, "Entidad Bancaria", "Entidad", "Banco", or empty)
    if normalize_text(payload.entity) in ("google wallet", "billetera de google", "google pay", "gpay", "entidad bancaria", "entidad bancaria co", "entidad", "banco", ""):
        matched_target = None
        for bank_alias, target_bank in [
            ("nu", "Nu Colombia"),
            ("5639", "Nu Colombia"),
            ("3887", "Nu Colombia"),
            ("mastercard debit", "Nu Colombia"),
            ("rappi", "RappiPay"),
            ("caja social", "Banco Caja Social"),
            ("finandina", "Finandina"),
            ("plenti", "Plenti (Ahorros)"),
            ("nequi", "Nequi"),
            ("daviplata", "Daviplata"),
        ]:
            if bank_alias in search_context:
                matched_target = target_bank
                break
        payload.entity = matched_target or "Nu Colombia"

    # 3. Resolve Entity and Account
    entity = resolve_entity(db, payload.entity)
    account = resolve_account(db, entity, payload.account)

    # 4. Resolve date and time (America/Bogota timezone, prioritizing Kpital Mobile capture timestamp)
    now_colombia = get_current_colombia_time()
    tx_dt_colombia = now_colombia
    if payload.timestamp_ms and float(payload.timestamp_ms) > 0:
        try:
            ts_val = float(payload.timestamp_ms)
            ts_sec = ts_val / 1000.0 if ts_val > 1e11 else ts_val
            tx_dt_colombia = datetime.fromtimestamp(ts_sec, tz=COLOMBIA_TZ)
        except Exception as e:
            logger.warning(f"[Webhook] Could not parse timestamp_ms={payload.timestamp_ms}: {e}")

    if payload.date and payload.date.strip():
        tx_date = payload.date.strip().split("T")[0]
    else:
        tx_date = tx_dt_colombia.strftime("%Y-%m-%d")

    if payload.time and payload.time.strip():
        raw_t = payload.time.strip()
        tx_time = f"{raw_t}:00" if len(raw_t) == 5 else raw_t
    else:
        tx_time = tx_dt_colombia.strftime("%H:%M:%S")

    # 4b. Check if this transaction is a Credit Card Purchase (e.g. Nu 3887, RappiCard)
    cf_temp = load_cash_flow_db(effective_uid)
    available_cards = cf_temp.get("creditCards", [])
    clean_acc_query = clean_account_query(payload.account)
    aq_clean_norm = normalize_text(clean_acc_query)

    is_cc_purchase = False
    matched_cc = None

    # Check if user selected a credit card from MacroDroid (only for debit / outgoing purchases)
    if tx_type == "debit":
        for c in available_cards:
            c_name_norm = normalize_text(c.get("name", ""))
            c_id_norm = normalize_text(c.get("id", ""))
            if (c_id_norm and c_id_norm == aq_clean_norm) or (c_name_norm and (c_name_norm in aq_clean_norm or aq_clean_norm in c_name_norm)):
                matched_cc = c
                is_cc_purchase = True
                break
            if "3887" in aq_clean_norm and ("3887" in c_name_norm or "nu" in c_name_norm):
                matched_cc = c
                is_cc_purchase = True
                break

    # Also detect from notification text (e.g., "tarjeta terminada en 3887 ha sido APROBADA")
    # Never override to credit_card if notification explicitly mentions debit card (e.g. "tarjeta débito terminada en 5639")
    is_explicit_debit_card = any(
        d in search_context
        for d in [
            "tarjeta debito",
            "tarjeta débito",
            "mastercard debit",
            "5639",
            "debito terminada",
            "débito terminada",
        ]
    )
    if not is_cc_purchase and not is_explicit_debit_card and tx_type == "debit":
        cc_notification_patterns = [
            "tarjeta de credito",
            "tarjeta de crédito",
            "3887",
            "0681",
            "rappicard",
        ]
        if any(p in search_context for p in cc_notification_patterns):
            is_cc_purchase = True
            if "0681" in search_context or "rappi" in search_context or "tarjeta visa" in search_context:
                matched_cc = next(
                    (c for c in available_cards if "rappi" in normalize_text(c.get("name", ""))),
                    None,
                )
            elif "3887" in search_context or "nu" in search_context:
                matched_cc = next(
                    (
                        c
                        for c in available_cards
                        if "3887" in normalize_text(c.get("name", ""))
                        or "nu" in normalize_text(c.get("name", ""))
                    ),
                    None,
                )
            if not matched_cc and available_cards:
                matched_cc = available_cards[0]

    # Override matched_cc if raw notification explicitly identifies Visa 0681 (RappiCard) even if payload.account said Nu
    if is_cc_purchase and ("0681" in search_context or "rappicard" in search_context or "tarjeta visa" in search_context):
        rappi_cc = next((c for c in available_cards if "rappi" in normalize_text(c.get("name", ""))), None)
        if rappi_cc:
            matched_cc = rappi_cc

    # Deduplicate double notifications (e.g. RappiPay + Google Wallet for the same credit card purchase on the same day & amount)
    if is_cc_purchase and matched_cc:
        target_cc_id = matched_cc.get("id")
        existing_cc_same_day = [
            e
            for e in (cf_temp.get("expensesLog") or [])
            if e.get("date") == tx_date
            and abs(float(e.get("amount") or 0) - amount_val) < 1.0
            and (e.get("paymentSource") or {}).get("type") == "credit_card"
            and (e.get("paymentSource") or {}).get("targetId") == target_cc_id
        ]
        if existing_cc_same_day and ("•" in (payload.raw_text or "") or "0681" in search_context):
            dup_cc = existing_cc_same_day[0]
            logger.info(
                f"[Webhook] Detected duplicate credit card notification on {target_cc_id} for ${amount_val} on {tx_date}; skipping duplicate charge."
            )
            return {
                "success": True,
                "message": "Compra con tarjeta ya registrada previamente (notificación duplicada Wallet/Banco)",
                "tx_id": dup_cc.get("id"),
                "deduplicated": True,
                "timestamp": now_colombia.isoformat(),
            }

    # 4c. Deduplicate if mobile app already pushed a direct fallback row during Render cold-start wake-up
    if payload.raw_text and payload.raw_text.strip():
        raw_clean = payload.raw_text.strip()
        existing_cf_dups = [
            e
            for e in (cf_temp.get("expensesLog") or [])
            if e.get("date") == tx_date
            and abs(float(e.get("amount") or 0) - amount_val) < 1.0
            and (e.get("rawText") == raw_clean or (e.get("extra_json") or {}).get("rawText") == raw_clean)
            and str(e.get("id", "")).startswith("cf_tx_mb_")
            and len(str(e.get("id", "")).split("_")[-1]) <= 4
        ]
        if existing_cf_dups:
            logger.info(
                f"[Webhook] Detected {len(existing_cf_dups)} direct mobile fallback row(s) for '{raw_clean[:40]}'; skipping duplicate webhook insert."
            )
            dup_item = existing_cf_dups[0]
            return {
                "success": True,
                "message": "Movimiento ya sincronizado previamente por fallback directo",
                "tx_id": dup_item.get("id"),
                "deduplicated": True,
                "timestamp": now_colombia.isoformat(),
            }

    # 5. Update Account Balance with Pocket Overdraft / Cascading Fallback
    previous_balance = float(account.get("balance", 0.0))
    is_pocket = account.get("type") == "pocket" or any(k in normalize_text(account.get("name")) for k in ["cajita", "bolsillo", "impresora"])
    cascaded = False
    covered_by_pocket = 0.0
    shortfall = 0.0
    principal_acc = None
    prev_principal_bal = 0.0
    new_principal_bal = 0.0

    if is_cc_purchase:
        # Credit Card purchases DO NOT deduct from bank savings/payroll accounts!
        new_balance = previous_balance
    elif tx_type == "debit" and is_pocket and amount_val > previous_balance:
        # Movement exceeds what this pocket has!
        # Fallback to the entity's Principal Account
        cascaded = True
        covered_by_pocket = max(0.0, previous_balance)
        shortfall = round(amount_val - covered_by_pocket, 2)

        # Look for entity's principal account
        candidates = [
            a for a in db.get("accounts", [])
            if a.get("entityId") == entity.get("id")
            and a.get("id") != account.get("id")
            and any(k in normalize_text(a.get("name")) for k in ["principal", "nomina", "cuenta", "ahorros", "debito"])
        ]
        if candidates:
            principal_acc = candidates[0]
        else:
            # Auto-create principal account if missing
            principal_acc = resolve_account(db, entity, "Cuenta Principal")

        # Pocket drops to 0
        new_balance = 0.0
        account["balance"] = 0.0

        # Shortfall is deducted from Principal Account
        prev_principal_bal = float(principal_acc.get("balance", 0.0))
        new_principal_bal = round(prev_principal_bal - shortfall, 2)
        principal_acc["balance"] = new_principal_bal

        for idx, a in enumerate(db.get("accounts", [])):
            if a.get("id") == account.get("id"):
                db["accounts"][idx]["balance"] = 0.0
            elif a.get("id") == principal_acc.get("id"):
                db["accounts"][idx]["balance"] = new_principal_bal
    else:
        new_balance = round(previous_balance + signed_amount, 2)
        account["balance"] = new_balance
        for idx, a in enumerate(db.get("accounts", [])):
            if a.get("id") == account.get("id"):
                db["accounts"][idx]["balance"] = new_balance
                break

    # 5b. Smart Detection: Credit Card Debt Payment (Abono a Tarjeta de Crédito)
    cc_payment_phrases = [
        "pagaste tu tarjeta", "pago de tu tarjeta", "pago de tarjeta", "pago tarjeta",
        "abono a tarjeta", "abono tarjeta", "pago de credito", "pago de crédito",
        "recibimos tu pago por", "recibimos tu pago", "pago de factura", "pago factura"
    ]
    card_tokens = ["tarjeta", "credito", "crédito", "nu", "rappi", "visa", "mastercard"]
    is_cc_payment = any(p in search_context for p in cc_payment_phrases) and (
        any(c in search_context for c in card_tokens) or "tarjeta" in search_context
    )

    detected_card_id = None
    detected_card_name = None
    if is_cc_payment:
        if any(k in search_context for k in ["nu", "mastercard"]):
            detected_card_id = "cc_nu"
            detected_card_name = "Tarjeta Nu Mastercard"
        elif any(k in search_context for k in ["rappi", "visa"]):
            detected_card_id = "cc_rappi"
            detected_card_name = "RappiCard Visa (MSI)"
        elif "nu" in normalize_text(entity.get("name", "")):
            detected_card_id = "cc_nu"
            detected_card_name = "Tarjeta Nu Mastercard"
        elif "rappi" in normalize_text(entity.get("name", "")):
            detected_card_id = "cc_rappi"
            detected_card_name = "RappiCard Visa (MSI)"

    # 6. Create Transaction Object & Clean Description
    tx_id = f"tx_mb_{int(now_colombia.timestamp() * 1000)}_{uuid.uuid4().hex[:6]}"
    clean_desc = payload.description.strip()
    generic_bad_descriptions = [
        "tu app", "app", "movimientos", "el detalle", "fue exitoso", "revisa en tus movimientos",
        "gasto", "gasto bancario", "movimiento", "los detalles de tu compra", "tus transacciones",
        "detalles de tu compra", "consulta los detalles"
    ]

    # Smart commerce extraction for Nu Colombia ("Compra por $627.626 en [Comercio]...") and Bancolombia/Rappi
    m_nu_compra = re.search(r"compra\s+(?:por\s+[\$\d\.,\s]+?)?\s*en\s+([A-Za-z0-9\*\.\-_\s]+?)(?:\.|\.\.\.|\,|$|consulta|los detalles)", payload.raw_text or "", re.IGNORECASE)

    if is_cc_payment:
        clean_desc = f"Pago {detected_card_name or 'Tarjeta de Crédito'}"
    elif is_cc_purchase:
        m_en = re.search(r"compra en\s+([A-Za-z0-9\*\.\-_\s]+?)\s+(?:por|\.|\.\.\.|\,|$)", payload.raw_text or "", re.IGNORECASE)
        m_aprob = re.search(r"en\s+([A-Za-z0-9\*\.\-_\s]+?)\s+por", payload.raw_text or "", re.IGNORECASE)
        if m_nu_compra and len(m_nu_compra.group(1).strip()) > 1 and not any(b in m_nu_compra.group(1).lower() for b in generic_bad_descriptions):
            clean_desc = f"Compra en {m_nu_compra.group(1).strip()}"
        elif m_en and len(m_en.group(1).strip()) > 1 and not any(b in m_en.group(1).lower() for b in generic_bad_descriptions):
            clean_desc = f"Compra en {m_en.group(1).strip()}"
        elif m_aprob and len(m_aprob.group(1).strip()) > 1:
            clean_desc = f"Compra en {m_aprob.group(1).strip()}"
        elif clean_desc and not any(b in clean_desc.lower() for b in generic_bad_descriptions + ["aprobada", "terminada en", "gasto", "movimiento"]):
            clean_desc = f"Compra {clean_desc}"
        else:
            clean_desc = f"Compra {matched_cc['name'] if matched_cc else 'Tarjeta Crédito'}"
    elif any(b in clean_desc.lower() for b in generic_bad_descriptions) or not clean_desc:
        if m_nu_compra and len(m_nu_compra.group(1).strip()) > 1 and not any(b in m_nu_compra.group(1).lower() for b in generic_bad_descriptions):
            clean_desc = f"Compra en {m_nu_compra.group(1).strip()}"
        else:
            pass
        m_sent_to = re.search(r"le enviaste a\s+([^.]+?)(?:\s+en su cuenta|\s+con tu|\.|\$|\.\.\.|$)", payload.raw_text or "", re.IGNORECASE)
        m_en = re.search(r"\ben\s+(?!su cuenta|tu cuenta)([A-Za-z0-9\s\.\-_]+?)(?:\s+por|\.|\.\.\.|\,|$)", payload.raw_text or "", re.IGNORECASE)
        m_via = re.search(r"a través de\s+([A-Za-z0-9\-\s]+?)(?:fue exitoso|\.|\.\.\.|$)", payload.raw_text or "", re.IGNORECASE)
        m_sender = re.search(r'(?:Nu\s*-\s*|Env[ií]o\s*-\s*)?(?:Banco\s+)?([A-Za-zÁÉÍÓÚÑáéíóúñ0-9\s]+?)\s+te\s+envi[oó]', payload.raw_text or "", re.IGNORECASE)
        if m_sent_to and len(m_sent_to.group(1).strip()) > 1:
            clean_desc = m_sent_to.group(1).strip()
        elif m_en and len(m_en.group(1).strip()) > 1:
            clean_desc = f"Compra en {m_en.group(1).strip()}"
        elif m_via:
            clean_desc = f"Envío {m_via.group(1).strip()}"
        elif m_sender and m_sender.group(1).strip():
            clean_desc = f"Consignación {m_sender.group(1).strip()}"
        elif "rappicuenta" in search_context:
            clean_desc = "Transferencia RappiCuenta"
        elif "debito" in search_context or "débito" in search_context:
            clean_desc = f"Gasto {account['name']}"
        else:
            clean_desc = "Gasto bancario" if tx_type == "debit" else "Abono bancario"

    if tx_type == "credit" and clean_desc.lower().startswith("compra "):
        clean_desc = clean_desc[7:].strip()

    if cascaded and principal_acc:
        if covered_by_pocket > 0:
            cascade_note = f" (Cascada: ${covered_by_pocket:,.0f} de {account['name']} + ${shortfall:,.0f} completados desde {principal_acc['name']})"
        else:
            cascade_note = f" (Cascada: 100% completado ${shortfall:,.0f} desde {principal_acc['name']} porque {account['name']} estaba en $0)"
        clean_desc += cascade_note

    tx_category = "Pago Tarjeta de Crédito" if is_cc_payment else (payload.category or "Gasto Móvil")

    new_tx = {
        "id": tx_id,
        "accountId": account["id"],
        "entityId": entity["id"],
        "date": tx_date,
        "time": tx_time,
        "description": clean_desc,
        "amount": signed_amount,
        "currency": account.get("currency", "COP"),
        "type": tx_type,
        "category": tx_category,
        "source": "macrodroid_webhook",
        "rawText": payload.raw_text or "",
        "cascaded": cascaded,
        "coveredByPocket": covered_by_pocket if cascaded else None,
        "shortfall": shortfall if cascaded else None,
        "fallbackAccountId": principal_acc["id"] if cascaded and principal_acc else None,
        "fallbackAccountName": principal_acc["name"] if cascaded and principal_acc else None,
        "createdAt": now_colombia.isoformat(),
    }

    if "transactions" not in db or not isinstance(db["transactions"], list):
        db["transactions"] = []

    # Insert at top of transactions list
    db["transactions"].insert(0, new_tx)

    # 7. Persist to DuckDB, Postgres, and JSON (Fixed Income)
    save_fixed_income_db(db, effective_uid)

    # 7b. Real-time direct push to Supabase PostgreSQL REST API (Single Source of Truth)
    try:
        fi_row = {
            "id": tx_id,
            "user_id": effective_uid,
            "account_id": account["id"],
            "entity_id": entity["id"],
            "date": tx_date,
            "time": tx_time,
            "description": clean_desc,
            "amount": signed_amount,
            "currency": account.get("currency", "COP"),
            "type": tx_type,
            "category": tx_category,
            "source": "macrodroid_webhook",
            "extra_json": new_tx,
            "created_at": now_colombia.isoformat(),
        }
        _push_to_supabase_rest("fi_transactions", [fi_row])

        # Real-time update of account balance in Supabase
        _patch_supabase_rest(
            "fi_accounts",
            f"id=eq.{account['id']}&user_id=eq.{effective_uid}",
            {"balance": new_balance, "updated_at": now_colombia.isoformat()},
        )
        if cascaded and principal_acc:
            _patch_supabase_rest(
                "fi_accounts",
                f"id=eq.{principal_acc['id']}&user_id=eq.{effective_uid}",
                {"balance": new_principal_bal, "updated_at": now_colombia.isoformat()},
            )
        logger.info(f"[Webhook] Pushed FI transaction {tx_id} directly to Supabase REST.")
    except Exception as e:
        logger.warning(f"[Webhook] Non-blocking Supabase FI push error: {e}")

    # 8. Dual-sync to Cash Flow (for real-time monthly budget tracking & card limit release)
    cf_synced = False
    card_limit_released = False
    try:
        cf = load_cash_flow_db(effective_uid)
        pay_day = int((cf.get("payrollAccount") or {}).get("payDay") or 25)
        try:
            import calendar
            from datetime import date as _dt_date, timedelta as _td
            y_int, m_int, d_int = [int(x) for x in tx_date[:10].split("-")]
            max_d = calendar.monthrange(y_int, m_int)[1]
            eff_d = _dt_date(y_int, m_int, min(pay_day, max_d))
            if eff_d.weekday() == 5:  # Saturday -> Friday
                eff_d -= _td(days=1)
            elif eff_d.weekday() == 6:  # Sunday -> Friday
                eff_d -= _td(days=2)
            tx_d_obj = _dt_date(y_int, m_int, d_int)
            if tx_d_obj >= eff_d:
                next_y = y_int + 1 if m_int == 12 else y_int
                next_m = 1 if m_int == 12 else m_int + 1
                computed_period = f"{next_y:04d}-{next_m:02d}"
            else:
                computed_period = f"{y_int:04d}-{m_int:02d}"
        except Exception:
            computed_period = tx_date[:7]

        saved_active_period = cf.get("activePeriod") or computed_period
        active_period = max(saved_active_period, computed_period)
        if active_period != saved_active_period:
            cf["activePeriod"] = active_period
        acc_name_norm = normalize_text(account.get("name") or "")
        is_payroll = (
            account.get("id") == "acc_nu_debito"
            or ("nomina" in acc_name_norm and "cajita" not in acc_name_norm)
            or account.get("accountCategory") == "payroll"
        )

        if is_cc_payment:
            # 8a. Match credit card and automatically release used limit
            cards = cf.get("creditCards", [])
            matched_card = None
            if detected_card_id:
                matched_card = next((c for c in cards if c.get("id") == detected_card_id), None)
            if not matched_card:
                matched_card = next((c for c in cards if (c.get("usedLimit") or 0) > 0), None) or (cards[0] if cards else None)

            if matched_card:
                old_used = float(matched_card.get("usedLimit", 0.0))
                new_used = max(0.0, round(old_used - amount_val, 2))
                matched_card["usedLimit"] = new_used
                card_limit_released = True
                clean_desc = f"Pago {matched_card['name']}"
                logger.info(f"[Webhook] Liberado cupo en {matched_card['name']}: {old_used} -> {new_used} COP")

            # Record in creditCardPayments
            if "creditCardPayments" not in cf or not isinstance(cf["creditCardPayments"], list):
                cf["creditCardPayments"] = []

            payment_entry = {
                "id": f"pay_{tx_id}",
                "period": active_period,
                "cardId": matched_card["id"] if matched_card else "cc_generic",
                "cardName": matched_card["name"] if matched_card else "Tarjeta de Crédito",
                "amount": amount_val,
                "currency": account.get("currency", "COP"),
                "date": tx_date,
                "time": tx_time,
                "description": f"Pago {matched_card['name'] if matched_card else 'Tarjeta'}",
                "sourceType": "payroll" if is_payroll else "fixed_pocket",
                "sourceAccountId": account.get("id"),
                "sourceAccount": account.get("name"),
                "notes": payload.raw_text or clean_desc,
                "createdAt": now_colombia.isoformat(),
            }
            cf["creditCardPayments"].insert(0, payment_entry)
            save_cash_flow_db(cf, effective_uid)
            cf_synced = True
            logger.info(f"[Webhook] Dual-synced credit card payment {tx_id} to Cash Flow creditCardPayments.")
        elif is_cc_purchase and matched_cc:
            # 8b. Credit card purchase: Increase used limit and record in expensesLog & creditPurchases
            cards = cf.get("creditCards", [])
            for c in cards:
                if c.get("id") == matched_cc["id"]:
                    old_u = float(c.get("usedLimit", 0.0))
                    c["usedLimit"] = round(old_u + amount_val, 2)
                    break

            if "expensesLog" not in cf or not isinstance(cf["expensesLog"], list):
                cf["expensesLog"] = []

            mobile_rubro_aliases = {
                "want_restaurants": ("want_dining", "Restaurantes, Cafés & Salidas", "wants"),
                "want_shopping": ("want_leisure", "Ocio, Hobbies & Compras", "wants"),
                "want_transport": ("need_health_transport", "Salud, EPS & Transporte", "needs"),
                "need_health": ("need_health_transport", "Salud, EPS & Transporte", "needs"),
                "need_rent": ("need_housing", "Arriendo / Vivienda & Admin", "needs"),
                "wealth_savings": ("wealth_high_yield", "Ahorro Alto Rendimiento (Nu / Plenti / CDTs)", "wealth"),
                "wealth_portfolio": ("wealth_tech_etf", "Portafolio Renta Variable (Al día / Tiempo Real)", "wealth"),
                "wealth_viaje": ("wealth_travel_goal", "Meta Viaje / Estudio", "wealth"),
            }
            raw_bid = (payload.budget_item_id or "").strip()
            raw_bname = (payload.budget_item_name or "").strip()
            raw_btype = (payload.budget_item_type or "").strip()
            if raw_bid in mobile_rubro_aliases:
                raw_bid, raw_bname, raw_btype = mobile_rubro_aliases[raw_bid]

            is_loan_tx = (
                raw_bid == "loan_receivable"
                or raw_btype in ("receivable", "loan")
            )
            assigned_budget_id = "loan_receivable" if is_loan_tx else (raw_bid or None)
            assigned_budget_name = (
                "🤝 Préstamos (Por Cobrar)"
                if is_loan_tx
                else (raw_bname if raw_bid else None)
            )
            assigned_budget_type = "receivable" if is_loan_tx else (raw_btype or "wants")

            # Auto-registrar nuevo rubro en el pilar si no existía (excepto rubros especiales sin cupo fijo)
            if (
                not is_loan_tx
                and payload.budget_item_id
                and payload.budget_item_id != "want_gastos_hormiga"
                and payload.budget_item_name
                and payload.budget_item_type in ["wealth", "needs", "wants"]
            ):
                target_pillar = payload.budget_item_type
                existing_items = cf.get(target_pillar, [])
                if not any(str(it.get("id")) == str(payload.budget_item_id) or it.get("name", "").lower() == payload.budget_item_name.lower() for it in existing_items):
                    new_item = {
                        "id": payload.budget_item_id,
                        "name": payload.budget_item_name,
                        "icon": "📁",
                        "amount": amount_val if target_pillar != "wealth" else 0.0,
                        "monthlyContribution": amount_val if target_pillar == "wealth" else 0.0,
                    }
                    existing_items.append(new_item)
                    cf[target_pillar] = existing_items
                    logger.info(f"[Webhook] Auto-creado nuevo rubro '{payload.budget_item_name}' en pilar {target_pillar}")

            # Parse optional installments count and interest mode from mobile account label
            acct_str = str(payload.account or "")
            inst_match = re.search(r"(\d+)\s*cuotas?", acct_str, re.IGNORECASE)
            parsed_installments = max(1, min(36, int(inst_match.group(1)))) if inst_match else 1
            is_std_interest = parsed_installments > 1 and bool(re.search(r"con\s+inter[eé]s|e\.?a\.?", acct_str, re.IGNORECASE)) and "0%" not in acct_str
            rate_match = re.search(r"(\d+(?:\.\d+)?)\s*%", acct_str)
            parsed_rate_ea = (
                float(rate_match.group(1))
                if (is_std_interest and rate_match)
                else (float(matched_cc.get("rateEA") or 24.5) if is_std_interest else 0.0)
            )
            parsed_interest_type = "standard_interest" if is_std_interest else "zero_interest"
            if parsed_installments > 1 and is_std_interest and parsed_rate_ea > 0:
                m_rate = ((1.0 + parsed_rate_ea / 100.0) ** (1.0 / 12.0)) - 1.0
                monthly_inst_val = round((amount_val * m_rate) / (1.0 - ((1.0 + m_rate) ** (-parsed_installments))))
            elif parsed_installments > 1:
                monthly_inst_val = round(amount_val / parsed_installments)
            else:
                monthly_inst_val = amount_val
            card_target_label = (
                f"{matched_cc['name']} ({parsed_installments} cuotas {parsed_rate_ea:g}% E.A.)"
                if (parsed_installments > 1 and is_std_interest)
                else (f"{matched_cc['name']} ({parsed_installments} cuotas 0% MSI)" if parsed_installments > 1 else matched_cc["name"])
            )
            cf_tx = {
                "id": f"cf_{tx_id}",
                "period": active_period,
                "budgetItemId": assigned_budget_id,
                "budgetItemName": assigned_budget_name,
                "budgetItemType": assigned_budget_type,
                "description": clean_desc,
                "amount": amount_val,
                "currency": "COP",
                "date": tx_date,
                "time": tx_time,
                "type": "debit",
                "isLoan": is_loan_tx,
                "loanAmount": amount_val if is_loan_tx else None,
                "loanRecipient": clean_desc if is_loan_tx else None,
                "loanStatus": "pending" if is_loan_tx else None,
                "paymentSource": {
                    "type": "credit_card",
                    "targetId": matched_cc["id"],
                    "targetName": card_target_label,
                    "installments": parsed_installments,
                    "interestType": parsed_interest_type,
                    "rateEA": parsed_rate_ea,
                },
                "createdAt": now_colombia.isoformat(),
            }
            cf["expensesLog"].insert(0, cf_tx)

            if "creditPurchases" not in cf or not isinstance(cf["creditPurchases"], list):
                cf["creditPurchases"] = []
            cf["creditPurchases"].insert(0, {
                "id": f"cp_{tx_id}",
                "cardId": matched_cc["id"],
                "description": clean_desc,
                "amount": amount_val,
                "totalAmount": amount_val,
                "installmentsCount": parsed_installments,
                "interestType": parsed_interest_type,
                "rateEA": parsed_rate_ea,
                "startPeriod": active_period,
                "monthlyInstallment": monthly_inst_val,
                "date": tx_date,
                "createdAt": now_colombia.isoformat(),
            })

            save_cash_flow_db(cf, effective_uid)
            cf_synced = True
            logger.info(f"[Webhook] Dual-synced credit purchase {tx_id} to {matched_cc['name']}: usedLimit increased by {amount_val} COP.")
        else:
            # 8c. Regular expense: Record in expensesLog
            if "expensesLog" not in cf or not isinstance(cf["expensesLog"], list):
                cf["expensesLog"] = []

            mobile_rubro_aliases = {
                "want_restaurants": ("want_dining", "Restaurantes, Cafés & Salidas", "wants"),
                "want_shopping": ("want_leisure", "Ocio, Hobbies & Compras", "wants"),
                "want_transport": ("need_health_transport", "Salud, EPS & Transporte", "needs"),
                "need_health": ("need_health_transport", "Salud, EPS & Transporte", "needs"),
                "need_rent": ("need_housing", "Arriendo / Vivienda & Admin", "needs"),
                "wealth_savings": ("wealth_high_yield", "Ahorro Alto Rendimiento (Nu / Plenti / CDTs)", "wealth"),
                "wealth_portfolio": ("wealth_tech_etf", "Portafolio Renta Variable (Al día / Tiempo Real)", "wealth"),
                "wealth_viaje": ("wealth_travel_goal", "Meta Viaje / Estudio", "wealth"),
            }
            raw_bid = (payload.budget_item_id or "").strip()
            raw_bname = (payload.budget_item_name or "").strip()
            raw_btype = (payload.budget_item_type or "").strip()
            if raw_bid in mobile_rubro_aliases:
                raw_bid, raw_bname, raw_btype = mobile_rubro_aliases[raw_bid]

            is_loan_tx = (
                raw_bid == "loan_receivable"
                or raw_btype in ("receivable", "loan")
            )
            is_debt_collection_tx = (
                tx_type == "credit"
                and (not raw_bid or raw_bid == "debt_collection" or "deudas pagadas" in raw_bname.lower())
            )
            assigned_budget_id = (
                "loan_receivable"
                if is_loan_tx
                else ("debt_collection" if is_debt_collection_tx else (raw_bid or None))
            )
            assigned_budget_name = (
                "🤝 Préstamos (Por Cobrar)"
                if is_loan_tx
                else (
                    "💸 Deudas Pagadas (Cobro de Préstamo)"
                    if is_debt_collection_tx
                    else (raw_bname if raw_bid else None)
                )
            )
            assigned_budget_type = (
                "receivable"
                if is_loan_tx
                else (
                    "income"
                    if is_debt_collection_tx
                    else (raw_btype or ("needs" if tx_type == "debit" else "income"))
                )
            )

            # Auto-registrar nuevo rubro en el pilar si no existía (excepto rubros especiales sin cupo fijo)
            if (
                not is_loan_tx
                and not is_debt_collection_tx
                and payload.budget_item_id
                and payload.budget_item_id not in ("want_gastos_hormiga", "debt_collection")
                and payload.budget_item_name
                and payload.budget_item_type in ["wealth", "needs", "wants"]
            ):
                target_pillar = payload.budget_item_type
                existing_items = cf.get(target_pillar, [])
                if not any(str(it.get("id")) == str(payload.budget_item_id) or it.get("name", "").lower() == payload.budget_item_name.lower() for it in existing_items):
                    new_item = {
                        "id": payload.budget_item_id,
                        "name": payload.budget_item_name,
                        "icon": "📁",
                        "amount": amount_val if target_pillar != "wealth" else 0.0,
                        "monthlyContribution": amount_val if target_pillar == "wealth" else 0.0,
                    }
                    existing_items.append(new_item)
                    cf[target_pillar] = existing_items
                    logger.info(f"[Webhook] Auto-creado nuevo rubro '{payload.budget_item_name}' en pilar {target_pillar}")

            cf_tx = {
                "id": f"cf_{tx_id}",
                "period": active_period,
                "budgetItemId": assigned_budget_id,
                "budgetItemName": assigned_budget_name,
                "budgetItemType": assigned_budget_type,
                "description": clean_desc,
                "amount": amount_val,
                "currency": account.get("currency", "COP"),
                "date": tx_date,
                "time": tx_time,
                "type": tx_type,
                "isLoan": is_loan_tx,
                "isDebtCollection": is_debt_collection_tx,
                "isDebtPayment": is_debt_collection_tx,
                "loanAmount": amount_val if is_loan_tx else None,
                "loanRecipient": clean_desc if is_loan_tx else None,
                "loanStatus": "pending" if is_loan_tx else None,
                "cascaded": cascaded,
                "shortfall": shortfall if cascaded else 0.0,
                "fallbackAccountName": principal_acc["name"] if cascaded and principal_acc else None,
                "paymentSource": {
                    "type": "payroll" if is_payroll else "fixed_pocket",
                    "targetId": account.get("id"),
                    "targetName": account.get("name"),
                },
                "createdAt": now_colombia.isoformat(),
            }
            cf["expensesLog"].insert(0, cf_tx)
            save_cash_flow_db(cf, effective_uid)
            cf_synced = True
            logger.info(f"[Webhook] Dual-synced transaction {tx_id} to Cash Flow expensesLog (period {active_period}).")

        # Real-time direct push to Supabase PostgreSQL REST API (Single Source of Truth)
        if cf_synced and cf_tx:
            try:
                cf_row = {
                    "id": cf_tx["id"],
                    "user_id": effective_uid,
                    "period": active_period,
                    "date": tx_date,
                    "time": tx_time,
                    "type": cf_tx.get("type", "debit"),
                    "amount": amount_val,
                    "currency": cf_tx.get("currency", "COP"),
                    "description": clean_desc,
                    "budget_item_id": cf_tx.get("budgetItemId"),
                    "budget_item_name": cf_tx.get("budgetItemName"),
                    "budget_item_type": cf_tx.get("budgetItemType"),
                    "payment_source_json": cf_tx.get("paymentSource"),
                    "extra_json": cf_tx,
                    "created_at": now_colombia.isoformat(),
                }
                _push_to_supabase_rest("cf_movements", [cf_row])

                if is_cc_purchase and matched_cc:
                    ps_meta = cf_tx.get("paymentSource") or {}
                    cp_inst = int(ps_meta.get("installments") or 1)
                    cp_int_type = ps_meta.get("interestType") or "zero_interest"
                    cp_rate_ea = float(ps_meta.get("rateEA") or 0)
                    if cp_inst > 1 and cp_int_type == "standard_interest" and cp_rate_ea > 0:
                        m_rate = ((1.0 + cp_rate_ea / 100.0) ** (1.0 / 12.0)) - 1.0
                        cp_monthly = round((amount_val * m_rate) / (1.0 - ((1.0 + m_rate) ** (-cp_inst))))
                    elif cp_inst > 1:
                        cp_monthly = round(amount_val / cp_inst)
                    else:
                        cp_monthly = amount_val
                    cp_item = {
                        "id": f"cp_{tx_id}",
                        "user_id": effective_uid,
                        "card_id": matched_cc["id"],
                        "description": clean_desc,
                        "total_amount": amount_val,
                        "installments_count": cp_inst,
                        "monthly_installment": cp_monthly,
                        "start_period": active_period,
                        "date": tx_date,
                        "extra_json": {
                            "id": f"cp_{tx_id}",
                            "date": tx_date,
                            "amount": amount_val,
                            "cardId": matched_cc["id"],
                            "createdAt": now_colombia.isoformat(),
                            "description": clean_desc,
                            "startPeriod": active_period,
                            "totalAmount": amount_val,
                            "installmentsCount": cp_inst,
                            "monthlyInstallment": cp_monthly,
                            "interestType": cp_int_type,
                            "rateEA": cp_rate_ea,
                        },
                        "created_at": now_colombia.isoformat(),
                    }
                    _push_to_supabase_rest("cf_credit_purchases", [cp_item])
                logger.info(f"[Webhook] Pushed CF movement {cf_tx['id']} directly to Supabase REST.")
            except Exception as e:
                logger.warning(f"[Webhook] Non-blocking Supabase CF push error: {e}")
    except Exception as e:
        logger.error(f"[Webhook] Failed to dual-sync to Cash Flow: {e}")

    logger.info(
        f"[Webhook] Successfully registered {tx_type.upper()} tx {tx_id}: "
        f"{signed_amount:,.2f} COP in '{account['name']}' ({entity['name']}). "
        f"Balance: {previous_balance:,.2f} -> {new_balance:,.2f} COP"
    )

    if is_cc_payment:
        action_msg = (
            f"Pago a {clean_desc} por ${amount_val:,.2f} COP registrado exitosamente desde '{account['name']}'. "
            f"¡Cupo de tarjeta liberado automáticamente en Flujo de Caja!"
        )
    elif is_cc_purchase and matched_cc:
        action_msg = (
            f"Compra con {matched_cc['name']} por ${amount_val:,.2f} COP en '{clean_desc}' registrada exitosamente. "
            f"Cupo usado actualizado en Flujo de Caja."
        )
    elif cascaded and principal_acc:
        action_msg = (
            f"Movimiento de ${amount_val:,.2f} COP procesado en cascada: "
            f"${covered_by_pocket:,.2f} COP cubiertos por '{account['name']}' (saldo $0) "
            f"y el faltante de ${shortfall:,.2f} COP completado desde '{principal_acc['name']}'."
        )
    else:
        action_label = "descontado" if tx_type == "debit" else "abonado"
        action_msg = (
            f"Se ha {action_label} exitosamente ${abs(signed_amount):,.2f} COP "
            f"en '{account['name']}' ({entity['name']})."
        )

    res_data = {
        "success": True,
        "message": action_msg,
        "tx_id": tx_id,
        "is_credit_card_payment": is_cc_payment,
        "card_limit_released": card_limit_released,
        "cascaded": cascaded,
        "shortfall": shortfall if cascaded else 0.0,
        "entity": {
            "id": entity["id"],
            "name": entity["name"],
        },
        "account": {
            "id": account["id"],
            "name": account["name"],
            "previous_balance": previous_balance,
            "new_balance": new_balance,
            "currency": account.get("currency", "COP"),
        },
        "transaction": new_tx,
        "cash_flow_synced": cf_synced,
        "timestamp": now_colombia.isoformat(),
    }
    if cascaded and principal_acc:
        res_data["principal_account"] = {
            "id": principal_acc["id"],
            "name": principal_acc["name"],
            "previous_balance": prev_principal_bal,
            "new_balance": new_principal_bal,
        }
    return res_data
