from __future__ import annotations

import math
import time


class ApiError(Exception):
    """Error de negocio con código HTTP."""

    def __init__(self, message: str, status: int = 400):
        super().__init__(message)
        self.message = message
        self.status = status


def now_ms() -> int:
    return int(time.time() * 1000)


def round_half_up(value: float) -> int:
    """Igual que roundToLong() de Kotlin para valores positivos."""
    return math.floor(value + 0.5)


def qty(value) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) \
            or abs(value) > 1e9:
        raise ApiError("Cantidad no válida.")
    return round(float(value), 4)


def cents(value, name: str = "importe") -> int:
    if isinstance(value, bool) or not isinstance(value, int) or not 0 <= value <= 10**14:
        raise ApiError(f"El {name} debe ser un número entero de centavos, no negativo.")
    return value


def text(value, name: str, required: bool = False, limit: int = 500) -> str:
    if value is None:
        value = ""
    if not isinstance(value, str):
        raise ApiError(f"El campo {name} debe ser texto.")
    value = value.strip()
    if required and not value:
        raise ApiError(f"Falta el campo {name}.")
    if len(value) > limit:
        raise ApiError(f"El campo {name} es demasiado largo.")
    return value
