from datetime import date, datetime
import hashlib
import secrets
import sqlite3
from pathlib import Path

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, EmailStr, Field

try:
    from backend.chat_model import answer as generate_chat_answer
    from backend.recommendations import get_recommendations
except ModuleNotFoundError:
    from chat_model import answer as generate_chat_answer
    from recommendations import get_recommendations

DB_PATH = Path(__file__).with_name("silver_navigator.db")
app = FastAPI(title="Silver Navigator API", version="0.3.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.get("/api/health")
def health():
    return {"status": "ok"}


def db():
    connection = sqlite3.connect(DB_PATH)
    connection.row_factory = sqlite3.Row
    connection.execute(
        """CREATE TABLE IF NOT EXISTS users (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            email TEXT UNIQUE NOT NULL,
            full_name TEXT NOT NULL,
            birth_date TEXT NOT NULL,
            password_hash TEXT NOT NULL,
            salt TEXT NOT NULL,
            created_at TEXT NOT NULL
        )"""
    )
    connection.execute(
        """CREATE TABLE IF NOT EXISTS assistant_messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id INTEGER,
            question TEXT NOT NULL,
            answer TEXT NOT NULL,
            created_at TEXT NOT NULL
        )"""
    )
    connection.execute(
        """CREATE TABLE IF NOT EXISTS reminders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id INTEGER,
            title TEXT NOT NULL,
            place TEXT NOT NULL,
            starts_at TEXT NOT NULL,
            notifications_enabled INTEGER NOT NULL DEFAULT 1,
            created_at TEXT NOT NULL
        )"""
    )
    connection.commit()
    return connection


class UserRegistration(BaseModel):
    email: EmailStr
    full_name: str = Field(min_length=2, max_length=120)
    birth_date: date
    password: str = Field(min_length=8, max_length=128)


class LoginRequest(BaseModel):
    email: EmailStr
    password: str


class ChatMessage(BaseModel):
    text: str = Field(min_length=1, max_length=2000)
    user_id: int | None = None


class Reminder(BaseModel):
    title: str = Field(min_length=1, max_length=160)
    place: str = Field(default="", max_length=240)
    starts_at: datetime
    user_id: int | None = None
    notifications_enabled: bool = True


def password_hash(password: str, salt: str) -> str:
    return hashlib.pbkdf2_hmac(
        "sha256", password.encode("utf-8"), salt.encode("utf-8"), 120_000
    ).hex()


@app.post("/api/auth/register")
def register(user: UserRegistration):
    salt = secrets.token_hex(16)
    connection = db()
    try:
        cursor = connection.execute(
            """INSERT INTO users(email, full_name, birth_date, password_hash, salt, created_at)
               VALUES (?, ?, ?, ?, ?, ?)""",
            (
                str(user.email).lower(),
                user.full_name.strip(),
                user.birth_date.isoformat(),
                password_hash(user.password, salt),
                salt,
                datetime.now().isoformat(),
            ),
        )
        connection.commit()
    except sqlite3.IntegrityError as error:
        raise HTTPException(409, "Пользователь с такой почтой уже зарегистрирован") from error
    finally:
        connection.close()
    return {"id": cursor.lastrowid, "email": str(user.email).lower(), "full_name": user.full_name.strip(), "birth_date": user.birth_date}


@app.post("/api/auth/login")
def login(request: LoginRequest):
    connection = db()
    user = connection.execute(
        "SELECT * FROM users WHERE email = ?", (str(request.email).lower(),)
    ).fetchone()
    connection.close()
    if not user or password_hash(request.password, user["salt"]) != user["password_hash"]:
        raise HTTPException(401, "Неверная почта или пароль")
    return {"id": user["id"], "email": user["email"], "full_name": user["full_name"], "birth_date": user["birth_date"]}


@app.get("/api/recommendations")
def recommendations():
    return get_recommendations()


@app.get("/api/ekp/capabilities")
def ekp_capabilities():
    return [
        {"title": "Платёжное приложение", "text": "Оплата покупок и получение пенсий, пособий и других выплат на карту."},
        {"title": "Оплата проезда", "text": "Специальный тариф в транспорте Санкт-Петербурга и запись проездных билетов."},
        {"title": "Цифровое здравоохранение", "text": "ЕКП можно предъявить в государственных медучреждениях как аналог полиса ОМС."},
        {"title": "Идентификационное приложение", "text": "ФИО, дата рождения, паспортные данные, СНИЛС, полис ОМС и фотография владельца."},
        {"title": "Персональные предложения", "text": "Предложения партнёров, сформированные на основе интересов держателя карты."},
        {"title": "Электронная подпись", "text": "Квалифицированная электронная подпись держателя карты для цифровых документов."},
        {"title": "Скидки и бонусы", "text": "Скидки у участников программы лояльности и баллы в магазине поощрений."},
        {"title": "Социальное обеспечение", "text": "Перевод пенсий, пособий и мер социальной поддержки на карту."},
        {"title": "Городской диалог и афиша", "text": "Электронные голосования и городские события Санкт-Петербурга."},
        {"title": "Активность и сертификаты", "text": "Мониторинг шагов, социальные сертификаты, читательский билет и льготные услуги."},
    ]


@app.post("/api/assistant")
def assistant(message: ChatMessage):
    answer = generate_chat_answer(message.text)
    connection = db()
    cursor = connection.execute(
        "INSERT INTO assistant_messages(user_id, question, answer, created_at) VALUES (?, ?, ?, ?)",
        (message.user_id, message.text, answer, datetime.now().isoformat()),
    )
    connection.commit()
    connection.close()
    return {"id": cursor.lastrowid, "question": message.text, "answer": answer, "created_at": datetime.now()}


@app.get("/api/assistant/history")
def assistant_history(user_id: int | None = None):
    connection = db()
    rows = connection.execute(
        """SELECT id, question, answer, created_at
           FROM assistant_messages
           WHERE user_id IS ? OR ? IS NULL
           ORDER BY id DESC LIMIT 100""",
        (user_id, user_id),
    ).fetchall()
    connection.close()
    return [dict(row) for row in rows]


@app.post("/api/reminders")
def create_reminder(reminder: Reminder):
    connection = db()
    cursor = connection.execute(
        """INSERT INTO reminders(user_id, title, place, starts_at, notifications_enabled, created_at)
           VALUES (?, ?, ?, ?, ?, ?)""",
        (
            reminder.user_id,
            reminder.title.strip(),
            reminder.place.strip(),
            reminder.starts_at.isoformat(),
            int(reminder.notifications_enabled),
            datetime.now().isoformat(),
        ),
    )
    connection.commit()
    connection.close()
    return {"id": cursor.lastrowid, "status": "created", "reminder": reminder}


@app.get("/api/reminders")
def list_reminders(user_id: int | None = None):
    connection = db()
    rows = connection.execute(
        """SELECT id, user_id, title, place, starts_at, notifications_enabled, created_at
           FROM reminders
           WHERE user_id IS ? OR ? IS NULL
           ORDER BY starts_at""",
        (user_id, user_id),
    ).fetchall()
    connection.close()
    return [dict(row) for row in rows]

