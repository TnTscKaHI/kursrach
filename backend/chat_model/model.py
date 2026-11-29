"""A small language-model adapter with an optional local Ollama backend."""

import json
import os
from urllib import request


OLLAMA_URL = os.getenv("OLLAMA_URL", "http://127.0.0.1:11434/api/chat")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "qwen2.5:0.5b")


def _ollama_answer(question: str) -> str | None:
    """Ask a local Ollama model when it is installed, then fall back safely."""

    payload = json.dumps(
        {
            "model": OLLAMA_MODEL,
            "stream": False,
            "messages": [
                {
                    "role": "system",
                    "content": "Отвечай по-русски кратко и понятно пожилому жителю Санкт-Петербурга. Не выдумывай персональное право на льготу. Советуй проверять условия на официальных городских сервисах.",
                },
                {"role": "user", "content": question},
            ],
        }
    ).encode("utf-8")
    try:
        request_object = request.Request(
            OLLAMA_URL,
            data=payload,
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with request.urlopen(request_object, timeout=2) as response:
            content = json.loads(response.read().decode("utf-8"))
        answer_text = content.get("message", {}).get("content", "").strip()
        return answer_text or None
    except (OSError, ValueError, KeyError):
        return None


def answer(question: str) -> str:
    """Generate a safe, concise answer for the current prototype.

    A trained local model or a hosted LLM can replace this function while the
    mobile client and API contract stay unchanged.
    """

    model_answer = _ollama_answer(question)
    if model_answer:
        return model_answer

    normalized = question.lower()
    if "проезд" in normalized or "транспорт" in normalized:
        return "Проверьте раздел «Оплата проезда» в возможностях ЕКП. Там указаны специальные тарифы и проездные билеты."
    if "жкх" in normalized or "коммун" in normalized:
        return "Для части категорий граждан доступна компенсация расходов на жильё и коммунальные услуги. Уточните льготную категорию в МФЦ или на Госуслугах Санкт-Петербурга."
    if "врач" in normalized or "поликлиник" in normalized:
        return "Запись к врачу доступна через городские медицинские сервисы. После записи добавьте дату и время в раздел «Напоминания»."
    return "Проверю доступные меры поддержки по вашему вопросу. Уточните льготную категорию и место регистрации, чтобы получить более точную подсказку."
