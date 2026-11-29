"""Small deterministic recommendation model used by the API.

The interface is intentionally isolated so it can later be replaced by a
trained classifier or an external ML service without changing API routes.
"""

from dataclasses import dataclass


@dataclass(frozen=True)
class Recommendation:
    title: str
    text: str
    kind: str


CATALOG = (
    Recommendation(
        "Льготный проезд по ЕКП",
        "Проверьте право на специальный тариф в транспорте Санкт-Петербурга.",
        "transport",
    ),
    Recommendation(
        "Компенсация расходов на ЖКХ",
        "Отдельные категории граждан могут получить компенсацию расходов на жильё и коммунальные услуги.",
        "housing",
    ),
    Recommendation(
        "Электронная запись к врачу",
        "Запишитесь в поликлинику через городские медицинские сервисы и сохраните визит в напоминаниях.",
        "health",
    ),
)


def get_recommendations() -> list[dict[str, str]]:
    """Return the current model output in the API representation."""

    return [recommendation.__dict__ for recommendation in CATALOG]
