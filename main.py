import sys
import os
import re
import json
import time
import locale
import ctypes
import ctypes.wintypes
import asyncio
import winreg
from concurrent.futures import ThreadPoolExecutor

from PIL import Image
import winocr
from deep_translator import GoogleTranslator
from pynput import mouse as pynput_mouse, keyboard as pynput_keyboard

from PyQt6.QtCore import (
    Qt, QRect, QPoint, QTimer, QThread, pyqtSignal, QAbstractNativeEventFilter
)
from PyQt6.QtGui import (
    QColor, QPainter, QFont, QFontMetrics, QPen, QBrush, QIcon, QPixmap,
    QImage, QGuiApplication, QCursor, QAction
)
from PyQt6.QtWidgets import (
    QApplication, QMainWindow, QWidget, QVBoxLayout, QHBoxLayout, QGridLayout,
    QLabel, QComboBox, QPushButton, QCheckBox, QSpinBox, QSlider, QGroupBox,
    QColorDialog, QSystemTrayIcon, QMenu, QLineEdit, QMessageBox
)
from PyQt6.QtNetwork import QLocalServer, QLocalSocket


APP_NAME = "ScreenTranslatorPortable"
SINGLE_INSTANCE_KEY = "ScreenTranslatorPortable_SingleInstance_v3"

# WinAPI constants
WM_HOTKEY = 0x0312
MOD_ALT = 0x0001
MOD_CONTROL = 0x0002
MOD_SHIFT = 0x0004
MOD_NOREPEAT = 0x4000

GWL_EXSTYLE = -20
WS_EX_LAYERED = 0x00080000
WS_EX_TRANSPARENT = 0x00000020
WS_EX_NOACTIVATE = 0x08000000
WS_EX_TOOLWINDOW = 0x00000080

DWMWA_EXTENDED_FRAME_BOUNDS = 9

user32 = ctypes.windll.user32
dwmapi = ctypes.windll.dwmapi


def get_app_dir() -> str:
    if getattr(sys, "frozen", False):
        return os.path.dirname(sys.executable)
    return os.path.dirname(os.path.abspath(__file__))


CONFIG_PATH = os.path.join(get_app_dir(), "config.json")


# ==================== UI LOCALIZATION ====================
UI_STRINGS = {
    "ru": {
        "title": "ScreenTranslator Portable",
        "status_ready": "Готов (Windows OCR: {langs})",
        "status_no_ocr": "Внимание: не найдены пакеты Windows OCR",
        "status_translating": "Перевод...",
        "ui_lang": "Интерфейс:",
        "grp_langs": "Языки перевода",
        "src_lang": "Язык оригинала (OCR):",
        "tgt_lang": "Переводить на:",
        "auto_ocr": "Авто (все установленные OCR)",
        "grp_hotkeys": "Горячие клавиши (кликни и нажми комбинацию)",
        "hk_full": "Перевести окно / экран:",
        "hk_region": "Перевести область / повтор:",
        "hk_new_region": "Выделить новую область:",
        "capture_mode": "Режим общего перевода:",
        "mode_screen": "Весь монитор (под курсором)",
        "mode_window": "Активное окно",
        "press_keys": "Нажмите комбинацию...",
        "grp_style": "Внешний вид плашек",
        "font_size": "Размер шрифта:",
        "auto_font": "Автоподбор",
        "text_color": "Цвет текста",
        "bg_color": "Цвет фона",
        "opacity": "Прозрачность фона:",
        "offset": "Смещение плашки:",
        "offset_center": "Ровно поверх текста",
        "offset_up": "Сместить выше",
        "offset_down": "Сместить ниже",
        "grp_sys": "Система (Portable)",
        "start_minimized": "Сворачивать в трей при запуске",
        "autostart": "Автозагрузка с Windows",
        "btn_preview": "Предпросмотр",
        "btn_tray": "Свернуть в трей",
        "btn_exit": "Выход",
        "tray_open": "Открыть настройки",
        "tray_full": "Перевести экран / окно",
        "tray_region": "Перевести область",
        "tray_new_region": "Выделить новую область",
        "tray_exit": "Выход",
        "tray_minimized_msg": "Программа свернута в трей и продолжает работать по горячим клавишам.",
        "btn_copy": "Копировать",
        "btn_new_area": "Новая область",
        "select_hint": "Выделите область мышкой (Esc или ПКМ — отмена)",
        "preview_sample_1": "Пример перевода интерфейса",
        "preview_sample_2": "Нажмите любую клавишу или кликните мышкой, чтобы скрыть",
        "no_text": "Текст не найден",
        "ocr_missing_lang": "В Windows не установлен OCR-пакет для «{lang}». Установите язык в параметрах Windows.",
    },
    "en": {
        "title": "ScreenTranslator Portable",
        "status_ready": "Ready (Windows OCR: {langs})",
        "status_no_ocr": "Warning: no Windows OCR packs found",
        "status_translating": "Translating...",
        "ui_lang": "Interface:",
        "grp_langs": "Translation Languages",
        "src_lang": "Source language (OCR):",
        "tgt_lang": "Translate to:",
        "auto_ocr": "Auto (all installed OCR)",
        "grp_hotkeys": "Hotkeys (click field & press keys)",
        "hk_full": "Translate window / screen:",
        "hk_region": "Translate region / repeat:",
        "hk_new_region": "Select new region:",
        "capture_mode": "Full capture mode:",
        "mode_screen": "Full monitor (under cursor)",
        "mode_window": "Active window",
        "press_keys": "Press key combination...",
        "grp_style": "Overlay Appearance",
        "font_size": "Font size:",
        "auto_font": "Auto-fit",
        "text_color": "Text color",
        "bg_color": "Background",
        "opacity": "Background opacity:",
        "offset": "Vertical offset:",
        "offset_center": "Directly over text",
        "offset_up": "Shift up",
        "offset_down": "Shift down",
        "grp_sys": "System (Portable)",
        "start_minimized": "Start minimized to tray",
        "autostart": "Run on Windows startup",
        "btn_preview": "Preview",
        "btn_tray": "Minimize to tray",
        "btn_exit": "Exit",
        "tray_open": "Open settings",
        "tray_full": "Translate screen / window",
        "tray_region": "Translate region",
        "tray_new_region": "Select new region",
        "tray_exit": "Exit",
        "tray_minimized_msg": "Minimized to tray. Hotkeys remain active.",
        "btn_copy": "Copy",
        "btn_new_area": "New area",
        "select_hint": "Drag to select region (Esc or Right-Click to cancel)",
        "preview_sample_1": "Sample UI translation",
        "preview_sample_2": "Press any key or click anywhere to dismiss",
        "no_text": "No text detected",
        "ocr_missing_lang": "Windows OCR pack for '{lang}' is not installed.",
    },
    "de": {
        "title": "ScreenTranslator Portable",
        "status_ready": "Bereit (Windows OCR: {langs})",
        "status_no_ocr": "Warnung: Keine Windows-OCR-Pakete gefunden",
        "status_translating": "Übersetze...",
        "ui_lang": "Sprache:",
        "grp_langs": "Übersetzungssprachen",
        "src_lang": "Quellsprache (OCR):",
        "tgt_lang": "Übersetzen in:",
        "auto_ocr": "Auto (alle installierten OCR)",
        "grp_hotkeys": "Tastenkombinationen (klicken & drücken)",
        "hk_full": "Fenster / Bildschirm übersetzen:",
        "hk_region": "Bereich übersetzen / wiederholen:",
        "hk_new_region": "Neuen Bereich wählen:",
        "capture_mode": "Vollbild-Modus:",
        "mode_screen": "Ganzer Monitor (unter Maus)",
        "mode_window": "Aktives Fenster",
        "press_keys": "Tasten drücken...",
        "grp_style": "Overlay-Design",
        "font_size": "Schriftgröße:",
        "auto_font": "Auto-Größe",
        "text_color": "Textfarbe",
        "bg_color": "Hintergrund",
        "opacity": "Deckkraft:",
        "offset": "Versatz:",
        "offset_center": "Direkt über Text",
        "offset_up": "Nach oben",
        "offset_down": "Nach unten",
        "grp_sys": "System (Portable)",
        "start_minimized": "Minimiert im Tray starten",
        "autostart": "Mit Windows starten",
        "btn_preview": "Vorschau",
        "btn_tray": "In Tray minimieren",
        "btn_exit": "Beenden",
        "tray_open": "Einstellungen öffnen",
        "tray_full": "Bildschirm übersetzen",
        "tray_region": "Bereich übersetzen",
        "tray_new_region": "Neuer Bereich",
        "tray_exit": "Beenden",
        "tray_minimized_msg": "Im Systemtray aktiv.",
        "btn_copy": "Kopieren",
        "btn_new_area": "Neuer Bereich",
        "select_hint": "Bereich mit Maus ziehen (Esc / Rechtsklick zum Abbrechen)",
        "preview_sample_1": "Beispiel-Übersetzung",
        "preview_sample_2": "Beliebige Taste oder Mausklick zum Ausblenden",
        "no_text": "Kein Text erkannt",
        "ocr_missing_lang": "Windows OCR-Paket für '{lang}' nicht installiert.",
    },
    "fr": {
        "title": "ScreenTranslator Portable",
        "status_ready": "Prêt (Windows OCR : {langs})",
        "status_no_ocr": "Attention : aucun pack OCR Windows",
        "status_translating": "Traduction...",
        "ui_lang": "Interface :",
        "grp_langs": "Langues de traduction",
        "src_lang": "Langue source (OCR) :",
        "tgt_lang": "Traduire vers :",
        "auto_ocr": "Auto (tous les OCR installés)",
        "grp_hotkeys": "Raccourcis clavier (cliquer et appuyer)",
        "hk_full": "Traduire fenêtre / écran :",
        "hk_region": "Traduire zone / répéter :",
        "hk_new_region": "Nouvelle zone :",
        "capture_mode": "Mode plein écran :",
        "mode_screen": "Moniteur entier (curseur)",
        "mode_window": "Fenêtre active",
        "press_keys": "Appuyez sur les touches...",
        "grp_style": "Apparence",
        "font_size": "Taille de police :",
        "auto_font": "Auto",
        "text_color": "Couleur du texte",
        "bg_color": "Fond",
        "opacity": "Opacité du fond :",
        "offset": "Décalage vertical :",
        "offset_center": "Sur le texte",
        "offset_up": "Vers le haut",
        "offset_down": "Vers le bas",
        "grp_sys": "Système (Portable)",
        "start_minimized": "Démarrer dans la barre d'état",
        "autostart": "Lancer avec Windows",
        "btn_preview": "Aperçu",
        "btn_tray": "Réduire dans le tray",
        "btn_exit": "Quitter",
        "tray_open": "Paramètres",
        "tray_full": "Traduire l'écran",
        "tray_region": "Traduire la zone",
        "tray_new_region": "Nouvelle zone",
        "tray_exit": "Quitter",
        "tray_minimized_msg": "Réduit dans la barre d'état.",
        "btn_copy": "Copier",
        "btn_new_area": "Nouvelle zone",
        "select_hint": "Glissez pour sélectionner (Échap / Clic droit pour annuler)",
        "preview_sample_1": "Exemple de traduction",
        "preview_sample_2": "Cliquez ou appuyez sur une touche pour fermer",
        "no_text": "Aucun texte détecté",
        "ocr_missing_lang": "Pack OCR Windows pour « {lang} » non installé.",
    },
    "zh": {
        "title": "ScreenTranslator Portable",
        "status_ready": "就绪 (Windows OCR: {langs})",
        "status_no_ocr": "警告：未找到 Windows OCR 语言包",
        "status_translating": "正在翻译...",
        "ui_lang": "界面语言:",
        "grp_langs": "翻译语言",
        "src_lang": "源语言 (OCR):",
        "tgt_lang": "目标语言:",
        "auto_ocr": "自动 (所有已安装的 OCR)",
        "grp_hotkeys": "快捷键 (点击输入框并按键)",
        "hk_full": "翻译全屏 / 窗口:",
        "hk_region": "翻译区域 / 重复上次:",
        "hk_new_region": "选择新区域:",
        "capture_mode": "全屏捕获模式:",
        "mode_screen": "整个显示器 (鼠标所在)",
        "mode_window": "当前活动窗口",
        "press_keys": "请按下组合键...",
        "grp_style": "悬浮标签外观",
        "font_size": "字体大小:",
        "auto_font": "自适应",
        "text_color": "文字颜色",
        "bg_color": "背景颜色",
        "opacity": "背景不透明度:",
        "offset": "垂直偏移:",
        "offset_center": "直接覆盖原文",
        "offset_up": "向上偏移",
        "offset_down": "向下偏移",
        "grp_sys": "系统 (便携版)",
        "start_minimized": "启动时最小化到托盘",
        "autostart": "随 Windows 自动启动",
        "btn_preview": "预览",
        "btn_tray": "最小化到托盘",
        "btn_exit": "退出",
        "tray_open": "打开设置",
        "tray_full": "翻译屏幕/窗口",
        "tray_region": "翻译区域",
        "tray_new_region": "选择新区域",
        "tray_exit": "退出",
        "tray_minimized_msg": "已最小化到系统托盘，快捷键继续有效。",
        "btn_copy": "复制",
        "btn_new_area": "新区域",
        "select_hint": "拖动鼠标选择区域 (Esc 或右键取消)",
        "preview_sample_1": "界面翻译示例",
        "preview_sample_2": "按任意键或点击鼠标隐藏",
        "no_text": "未检测到文本",
        "ocr_missing_lang": "Windows 未安装「{lang}」OCR 语言包。",
    },
    "es": {
        "title": "ScreenTranslator Portable",
        "status_ready": "Listo (Windows OCR: {langs})",
        "status_no_ocr": "Aviso: sin paquetes Windows OCR",
        "status_translating": "Traduciendo...",
        "ui_lang": "Interfaz:",
        "grp_langs": "Idiomas de traducción",
        "src_lang": "Idioma original (OCR):",
        "tgt_lang": "Traducir a:",
        "auto_ocr": "Auto (todos los OCR instalados)",
        "grp_hotkeys": "Atajos de teclado (clic y pulsar)",
        "hk_full": "Traducir ventana / pantalla:",
        "hk_region": "Traducir área / repetir:",
        "hk_new_region": "Seleccionar nueva área:",
        "capture_mode": "Modo de captura completa:",
        "mode_screen": "Monitor completo (cursor)",
        "mode_window": "Ventana activa",
        "press_keys": "Pulsa la combinación...",
        "grp_style": "Apariencia",
        "font_size": "Tamaño de fuente:",
        "auto_font": "Autoajuste",
        "text_color": "Color texto",
        "bg_color": "Color fondo",
        "opacity": "Opacidad del fondo:",
        "offset": "Desplazamiento:",
        "offset_center": "Sobre el texto",
        "offset_up": "Hacia arriba",
        "offset_down": "Hacia abajo",
        "grp_sys": "Sistema (Portable)",
        "start_minimized": "Iniciar minimizado en bandeja",
        "autostart": "Iniciar con Windows",
        "btn_preview": "Vista previa",
        "btn_tray": "Minimizar a bandeja",
        "btn_exit": "Salir",
        "tray_open": "Configuración",
        "tray_full": "Traducir pantalla",
        "tray_region": "Traducir área",
        "tray_new_region": "Nueva área",
        "tray_exit": "Salir",
        "tray_minimized_msg": "Minimizado en la bandeja del sistema.",
        "btn_copy": "Copiar",
        "btn_new_area": "Nueva área",
        "select_hint": "Arrastra para seleccionar (Esc o clic derecho para cancelar)",
        "preview_sample_1": "Ejemplo de traducción",
        "preview_sample_2": "Pulsa cualquier tecla o haz clic para cerrar",
        "no_text": "No se detectó texto",
        "ocr_missing_lang": "Paquete OCR de Windows para '{lang}' no instalado.",
    },
}

UI_LANG_LIST = [
    ("ru", "Русский"),
    ("en", "English"),
    ("de", "Deutsch"),
    ("fr", "Français"),
    ("zh", "中文"),
    ("es", "Español"),
]

# (code, label, google_code, script_regex_or_None)
SOURCE_LANGUAGES = [
    ("auto", "AUTO", "auto", None),
    ("en", "English (EN)", "en", r"[A-Za-z]"),
    ("ru", "Русский (RU)", "ru", r"[А-Яа-яЁё]"),
    ("de", "Deutsch (DE)", "de", r"[A-Za-zÄÖÜäöüß]"),
    ("fr", "Français (FR)", "fr", r"[A-Za-zÀ-ÿ]"),
    ("zh-Hans", "中文 简体 (ZH)", "zh-CN", r"[\u4e00-\u9fff]"),
    ("zh-Hant", "中文 繁體 (ZH-TW)", "zh-TW", r"[\u4e00-\u9fff]"),
    ("ja", "日本語 (JA)", "ja", r"[\u3040-\u30ff\u4e00-\u9fff]"),
    ("ko", "한국어 (KO)", "ko", r"[\uac00-\ud7af]"),
    ("es", "Español (ES)", "es", r"[A-Za-zÁÉÍÓÚÑáéíóúñ]"),
    ("pl", "Polski (PL)", "pl", r"[A-Za-zĄĆĘŁŃÓŚŹŻąćęłńóśźż]"),
    ("uk", "Українська (UK)", "uk", r"[А-Яа-яЇїІіЄєҐґ]"),
]

TARGET_LANGUAGES = [
    ("ru", "Русский (RU)"),
    ("en", "English (EN)"),
    ("de", "Deutsch (DE)"),
    ("fr", "Français (FR)"),
    ("zh-CN", "中文 简体 (ZH)"),
    ("es", "Español (ES)"),
    ("uk", "Українська (UK)"),
    ("pl", "Polski (PL)"),
    ("ja", "日本語 (JA)"),
]


def detect_system_ui_lang() -> str:
    try:
        loc = locale.getdefaultlocale()[0] or "en"
        short = loc.split("_")[0].lower()
        if short in UI_STRINGS:
            return short
    except Exception:
        pass
    return "ru"


DEFAULT_CONFIG = {
    "ui_lang": detect_system_ui_lang(),
    "source_lang": "auto",
    "target_lang": "ru",
    "capture_mode": "window",  # "window" or "screen"
    "hotkey_full": {"mods": MOD_CONTROL | MOD_SHIFT, "vk": 0x4B, "label": "Ctrl + Shift + K"},
    "hotkey_region": {"mods": MOD_CONTROL | MOD_SHIFT, "vk": 0x4C, "label": "Ctrl + Shift + L"},
    "hotkey_new_region": {"mods": MOD_CONTROL | MOD_SHIFT, "vk": 0x52, "label": "Ctrl + Shift + R"},
    "font_size": 12,
    "auto_font": True,
    "text_color": "#FFFFFF",
    "bg_color": "#14161D",
    "bg_opacity": 88,
    "offset_mode": "center",  # "center", "up", "down"
    "start_minimized": False,
    "autostart": False,
    "last_region": None,  # [x, y, w, h] in logical coords
}


def load_config() -> dict:
    cfg = json.loads(json.dumps(DEFAULT_CONFIG))
    if os.path.exists(CONFIG_PATH):
        try:
            with open(CONFIG_PATH, "r", encoding="utf-8") as f:
                data = json.load(f)
            cfg.update(data)
        except Exception:
            pass
    return cfg


def save_config(cfg: dict):
    try:
        with open(CONFIG_PATH, "w", encoding="utf-8") as f:
            json.dump(cfg, f, ensure_ascii=False, indent=2)
    except Exception:
        pass


def set_windows_autostart(enabled: bool):
    key_path = r"Software\Microsoft\Windows\CurrentVersion\Run"
    try:
        key = winreg.OpenKey(winreg.HKEY_CURRENT_USER, key_path, 0, winreg.KEY_SET_VALUE)
        if enabled:
            if getattr(sys, "frozen", False):
                cmd = f'"{sys.executable}"'
            else:
                cmd = f'"{sys.executable}" "{os.path.abspath(__file__)}"'
            winreg.SetValueEx(key, APP_NAME, 0, winreg.REG_SZ, cmd)
        else:
            try:
                winreg.DeleteValue(key, APP_NAME)
            except FileNotFoundError:
                pass
        winreg.CloseKey(key)
    except Exception:
        pass


def get_installed_ocr_languages() -> list[str]:
    try:
        from winsdk.windows.media.ocr import OcrEngine
        return [lang.language_tag for lang in OcrEngine.available_recognizer_languages]
    except Exception:
        try:
            from winrt.windows.media.ocr import OcrEngine
            return [lang.language_tag for lang in OcrEngine.available_recognizer_languages]
        except Exception:
            return []


def resolve_ocr_tag(requested: str, installed: list[str]) -> str | None:
    if not installed:
        return requested
    req_low = requested.lower()
    for tag in installed:
        if tag.lower() == req_low:
            return tag
    for tag in installed:
        if tag.lower().startswith(req_low + "-") or req_low.startswith(tag.lower().split("-")[0]):
            if req_low.startswith("zh") and not tag.lower().startswith("zh"):
                continue
            if req_low == "zh-hans" and "hant" in tag.lower():
                continue
            if req_low == "zh-hant" and "hans" in tag.lower():
                continue
            return tag
    return None


def vk_to_name(vk: int) -> str:
    special = {
        0x20: "Space", 0x09: "Tab", 0x0D: "Enter", 0x1B: "Esc",
        0x2D: "Ins", 0x2E: "Del", 0x24: "Home", 0x23: "End",
        0x21: "PgUp", 0x22: "PgDn", 0xC0: "`",
    }
    if vk in special:
        return special[vk]
    if 0x30 <= vk <= 0x39 or 0x41 <= vk <= 0x5A:
        return chr(vk)
    if 0x70 <= vk <= 0x7B:
        return f"F{vk - 0x6F}"
    return f"Key({vk})"


def format_hotkey(mods: int, vk: int) -> str:
    parts = []
    if mods & MOD_CONTROL:
        parts.append("Ctrl")
    if mods & MOD_SHIFT:
        parts.append("Shift")
    if mods & MOD_ALT:
        parts.append("Alt")
    parts.append(vk_to_name(vk))
    return " + ".join(parts)


def make_app_icon() -> QIcon:
    pix = QPixmap(64, 64)
    pix.fill(Qt.GlobalColor.transparent)
    p = QPainter(pix)
    p.setRenderHint(QPainter.RenderHint.Antialiasing)
    p.setBrush(QColor("#3B82F6"))
    p.setPen(Qt.PenStyle.NoPen)
    p.drawRoundedRect(4, 4, 56, 56, 14, 14)
    p.setPen(QColor("#FFFFFF"))
    p.setFont(QFont("Segoe UI", 24, QFont.Weight.Bold))
    p.drawText(pix.rect(), Qt.AlignmentFlag.AlignCenter, "A文")
    p.end()
    return QIcon(pix)


# ==================== WIN32 HOTKEY FILTER ====================
class WinHotkeyFilter(QAbstractNativeEventFilter):
    def __init__(self, callback):
        super().__init__()
        self.callback = callback

    def nativeEventFilter(self, eventType, message):
        if eventType in (b"windows_generic_MSG", b"windows_dispatcher_MSG"):
            msg = ctypes.wintypes.MSG.from_address(int(message))
            if msg.message == WM_HOTKEY:
                self.callback(int(msg.wParam))
                return True, 0
        return False, 0


# ==================== CUSTOM HOTKEY INPUT ====================
class HotkeyEdit(QLineEdit):
    hotkeyChanged = pyqtSignal(dict)

    def __init__(self, hk_dict: dict, prompt_text: str):
        super().__init__()
        self.setReadOnly(True)
        self.hk = dict(hk_dict)
        self.prompt_text = prompt_text
        self.recording = False
        self.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.setText(self.hk["label"])
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def set_prompt_text(self, text: str):
        self.prompt_text = text
        if self.recording:
            self.setText(self.prompt_text)

    def mousePressEvent(self, event):
        self.recording = True
        self.setText(self.prompt_text)
        self.setProperty("recording", True)
        self.style().unpolish(self)
        self.style().polish(self)
        self.setFocus()

    def focusOutEvent(self, event):
        if self.recording:
            self.recording = False
            self.setText(self.hk["label"])
            self.setProperty("recording", False)
            self.style().unpolish(self)
            self.style().polish(self)
        super().focusOutEvent(event)

    def keyPressEvent(self, event):
        if not self.recording:
            return
        vk = int(event.nativeVirtualKey())
        # Ignore bare modifiers
        if vk in (0, 0x10, 0x11, 0x12, 0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0x5B, 0x5C):
            return
        if vk == 0x1B:  # Esc cancels recording
            self.clearFocus()
            return

        qt_mods = event.modifiers()
        mods = 0
        if qt_mods & Qt.KeyboardModifier.ControlModifier:
            mods |= MOD_CONTROL
        if qt_mods & Qt.KeyboardModifier.ShiftModifier:
            mods |= MOD_SHIFT
        if qt_mods & Qt.KeyboardModifier.AltModifier:
            mods |= MOD_ALT

        # Require at least one modifier or F1-F12 to avoid hijacking normal typing
        if mods == 0 and not (0x70 <= vk <= 0x7B):
            return

        self.hk = {"mods": mods, "vk": vk, "label": format_hotkey(mods, vk)}
        self.recording = False
        self.setText(self.hk["label"])
        self.setProperty("recording", False)
        self.style().unpolish(self)
        self.style().polish(self)
        self.clearFocus()
        self.hotkeyChanged.emit(self.hk)


# ==================== SCREEN CAPTURE HELPERS ====================
def capture_logical_rect(rect: QRect) -> tuple[Image.Image | None, QRect]:
    center = rect.center()
    screen = QGuiApplication.screenAt(center) or QGuiApplication.primaryScreen()
    if screen is None:
        return None, rect
    s_geo = screen.geometry()
    clipped = rect.intersected(s_geo)
    if clipped.width() < 5 or clipped.height() < 5:
        return None, clipped

    local_x = clipped.x() - s_geo.x()
    local_y = clipped.y() - s_geo.y()
    pixmap = screen.grabWindow(0, local_x, local_y, clipped.width(), clipped.height())
    qimg = pixmap.toImage().convertToFormat(QImage.Format.Format_RGBA8888)
    ptr = qimg.bits()
    ptr.setsize(qimg.sizeInBytes())
    pil_img = Image.frombytes(
        "RGBA",
        (qimg.width(), qimg.height()),
        bytes(ptr),
        "raw",
        "RGBA",
        qimg.bytesPerLine(),
        1,
    ).convert("RGB")
    return pil_img, clipped


def get_active_window_logical_rect(own_hwnd: int) -> QRect:
    hwnd = user32.GetForegroundWindow()
    if hwnd and hwnd != own_hwnd:
        rect = ctypes.wintypes.RECT()
        res = dwmapi.DwmGetWindowAttribute(
            hwnd, DWMWA_EXTENDED_FRAME_BOUNDS, ctypes.byref(rect), ctypes.sizeof(rect)
        )
        if res != 0:
            user32.GetWindowRect(hwnd, ctypes.byref(rect))
        pw = rect.right - rect.left
        ph = rect.bottom - rect.top
        if pw > 100 and ph > 60:
            # Convert physical window rect to Qt logical rect via matching screen
            for screen in QGuiApplication.screens():
                dpr = screen.devicePixelRatio()
                sg = screen.geometry()
                # Physical center check
                phys_x1 = sg.x() * dpr
                phys_y1 = sg.y() * dpr
                phys_x2 = phys_x1 + sg.width() * dpr
                phys_y2 = phys_y1 + sg.height() * dpr
                cx = (rect.left + rect.right) / 2
                cy = (rect.top + rect.bottom) / 2
                if phys_x1 <= cx <= phys_x2 and phys_y1 <= cy <= phys_y2:
                    lx = int(sg.x() + (rect.left - phys_x1) / dpr)
                    ly = int(sg.y() + (rect.top - phys_y1) / dpr)
                    lw = int(pw / dpr)
                    lh = int(ph / dpr)
                    return QRect(lx, ly, lw, lh).intersected(sg)
    # Fallback to monitor under cursor
    screen = QGuiApplication.screenAt(QCursor.pos()) or QGuiApplication.primaryScreen()
    return screen.geometry()


# ==================== OCR + TRANSLATION WORKER ====================
def box_iou(a, b) -> float:
    ax1, ay1, aw, ah = a
    bx1, by1, bw, bh = b
    ax2, ay2 = ax1 + aw, ay1 + ah
    bx2, by2 = bx1 + bw, by1 + bh
    ix1, iy1 = max(ax1, bx1), max(ay1, by1)
    ix2, iy2 = min(ax2, bx2), min(ay2, by2)
    inter = max(0, ix2 - ix1) * max(0, iy2 - iy1)
    if inter <= 0:
        return 0.0
    union = aw * ah + bw * bh - inter
    return inter / union if union > 0 else 0.0


class TranslationWorker(QThread):
    finished = pyqtSignal(list, str, QRect, bool)  # items, error_msg, capture_rect, is_region

    def __init__(
        self,
        pil_img: Image.Image,
        capture_rect: QRect,
        source_lang: str,
        target_lang: str,
        installed_ocr: list[str],
        is_region: bool,
        ui_lang: str,
    ):
        super().__init__()
        self.pil_img = pil_img
        self.capture_rect = capture_rect
        self.source_lang = source_lang
        self.target_lang = target_lang
        self.installed_ocr = installed_ocr
        self.is_region = is_region
        self.ui_lang = ui_lang

    async def _run_ocr_single(self, img: Image.Image, lang_tag: str) -> list[dict]:
        res = await winocr.recognize_pil(img, lang=lang_tag)
        lines_out = []
        for line in res.lines:
            text = (line.text or "").strip()
            if not text or not line.words:
                continue
            xs = [w.bounding_rect.x for w in line.words]
            ys = [w.bounding_rect.y for w in line.words]
            x2s = [w.bounding_rect.x + w.bounding_rect.width for w in line.words]
            y2s = [w.bounding_rect.y + w.bounding_rect.height for w in line.words]
            x1, y1 = min(xs), min(ys)
            bw, bh = max(x2s) - x1, max(y2s) - y1
            if bw > 2 and bh > 2:
                lines_out.append({"text": text, "box": (x1, y1, bw, bh), "lang": lang_tag})
        return lines_out

    def _script_score(self, text: str, lang_tag: str) -> int:
        lt = lang_tag.lower()
        if lt.startswith("zh"):
            return len(re.findall(r"[\u4e00-\u9fff]", text)) * 3
        if lt.startswith("ja"):
            return len(re.findall(r"[\u3040-\u30ff\u4e00-\u9fff]", text)) * 3
        if lt.startswith("ko"):
            return len(re.findall(r"[\uac00-\ud7af]", text)) * 3
        if lt.startswith(("ru", "uk")):
            return len(re.findall(r"[А-Яа-яЁёЇїІіЄє]", text)) * 2
        return len(re.findall(r"[A-Za-zÄÖÜäöüßÀ-ÿ]", text))

    def _batch_translate(self, texts: list[str], src_google: str, tgt_google: str) -> list[str]:
        if not texts:
            return []
        clean_texts = [t.replace("\n", " ").strip() for t in texts]
        results = list(clean_texts)

        # Group into chunks up to 3500 chars for 1 fast HTTP request per chunk
        chunks = []
        cur_indices, cur_lines, cur_len = [], [], 0
        for idx, txt in enumerate(clean_texts):
            if cur_len + len(txt) + 1 > 3500 and cur_lines:
                chunks.append((cur_indices, cur_lines))
                cur_indices, cur_lines, cur_len = [], [], 0
            cur_indices.append(idx)
            cur_lines.append(txt)
            cur_len += len(txt) + 1
        if cur_lines:
            chunks.append((cur_indices, cur_lines))

        for indices, lines in chunks:
            try:
                joined = "\n".join(lines)
                translated = GoogleTranslator(source=src_google, target=tgt_google).translate(joined)
                split_lines = translated.split("\n") if translated else []
                if len(split_lines) == len(lines):
                    for i, tr in zip(indices, split_lines):
                        results[i] = tr.strip()
                    continue
            except Exception:
                pass

            # Fallback per-line in parallel if line count mismatched
            def tr_one(s):
                try:
                    return GoogleTranslator(source=src_google, target=tgt_google).translate(s) or s
                except Exception:
                    return s

            with ThreadPoolExecutor(max_workers=5) as ex:
                mapped = list(ex.map(tr_one, lines))
            for i, tr in zip(indices, mapped):
                results[i] = tr.strip()

        return results

    def run(self):
        strings = UI_STRINGS.get(self.ui_lang, UI_STRINGS["ru"])
        loop = asyncio.new_event_loop()
        asyncio.set_event_loop(loop)
        try:
            # Upscale tiny regions for much sharper OCR
            img = self.pil_img
            ocr_scale = 1.0
            if img.width < 400 or img.height < 120:
                ocr_scale = 2.0
                img = img.resize((img.width * 2, img.height * 2), Image.Resampling.LANCZOS)

            raw_lines = []
            if self.source_lang == "auto":
                # Pick distinct script families among installed OCR languages (CJK, Cyrillic, Latin)
                langs_to_try = []
                seen_groups = set()
                for tag in self.installed_ocr:
                    base = tag.split("-")[0].lower()
                    if base in ("zh", "ja", "ko"):
                        grp = tag.lower()[:7]
                    elif base in ("ru", "uk"):
                        grp = "cyr"
                    else:
                        grp = "lat"
                    # Prefer CJK/Latin/Cyrillic representatives
                    if grp not in seen_groups:
                        seen_groups.add(grp)
                        langs_to_try.append(tag)
                if not langs_to_try:
                    langs_to_try = ["en"]

                collected = []
                for tag in langs_to_try:
                    try:
                        collected.extend(loop.run_until_complete(self._run_ocr_single(img, tag)))
                    except Exception:
                        pass

                # Deduplicate overlapping boxes, keeping best script match
                for item in collected:
                    score = self._script_score(item["text"], item["lang"])
                    item["score"] = score
                    replaced = False
                    for idx, existing in enumerate(raw_lines):
                        if box_iou(item["box"], existing["box"]) > 0.4:
                            if score > existing["score"]:
                                raw_lines[idx] = item
                            replaced = True
                            break
                    if not replaced:
                        raw_lines.append(item)
                src_google = "auto"
            else:
                resolved = resolve_ocr_tag(self.source_lang, self.installed_ocr)
                if not resolved:
                    self.finished.emit(
                        [],
                        strings["ocr_missing_lang"].format(lang=self.source_lang),
                        self.capture_rect,
                        self.is_region,
                    )
                    return
                raw_lines = loop.run_until_complete(self._run_ocr_single(img, resolved))

                # Apply script filter when user explicitly forced a language
                src_meta = next((s for s in SOURCE_LANGUAGES if s[0] == self.source_lang), None)
                src_google = src_meta[2] if src_meta else "auto"
                regex = src_meta[3] if src_meta else None
                if regex:
                    raw_lines = [ln for ln in raw_lines if re.search(regex, ln["text"])]

            if not raw_lines:
                self.finished.emit([], strings["no_text"], self.capture_rect, self.is_region)
                return

            # Sort top-to-bottom, left-to-right
            raw_lines.sort(key=lambda r: (round(r["box"][1] / 12), r["box"][0]))

            texts = [r["text"] for r in raw_lines]
            translated_texts = self._batch_translate(texts, src_google, self.target_lang)

            scale_x = self.capture_rect.width() / (self.pil_img.width * ocr_scale)
            scale_y = self.capture_rect.height() / (self.pil_img.height * ocr_scale)

            items = []
            for r, tr in zip(raw_lines, translated_texts):
                bx, by, bw, bh = r["box"]
                lx = int(self.capture_rect.x() + bx * scale_x)
                ly = int(self.capture_rect.y() + by * scale_y)
                lw = max(20, int(bw * scale_x))
                lh = max(14, int(bh * scale_y))
                items.append({"rect": QRect(lx, ly, lw, lh), "orig": r["text"], "text": tr})

            self.finished.emit(items, "", self.capture_rect, self.is_region)
        except Exception as exc:
            self.finished.emit([], str(exc), self.capture_rect, self.is_region)
        finally:
            loop.close()


# ==================== REGION SELECTOR OVERLAY ====================
class RegionSelector(QWidget):
    regionSelected = pyqtSignal(QRect)
    cancelled = pyqtSignal()

    def __init__(self, hint_text: str, prev_region: QRect | None = None):
        super().__init__()
        self.hint_text = hint_text
        self.prev_region = prev_region
        self.start_pos: QPoint | None = None
        self.cur_pos: QPoint | None = None

        self.setWindowFlags(
            Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.Tool
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setCursor(Qt.CursorShape.CrossCursor)

        # Cover all monitors
        vgeo = QRect()
        for s in QGuiApplication.screens():
            vgeo = vgeo.united(s.geometry())
        self.setGeometry(vgeo)

    def paintEvent(self, event):
        p = QPainter(self)
        p.fillRect(self.rect(), QColor(0, 0, 0, 95))

        # Show faint guide of previous region if any
        if self.prev_region and not self.start_pos:
            local_prev = QRect(
                self.mapFromGlobal(self.prev_region.topLeft()),
                self.prev_region.size(),
            )
            pen = QPen(QColor(59, 130, 246, 170), 2, Qt.PenStyle.DashLine)
            p.setPen(pen)
            p.setBrush(QColor(59, 130, 246, 25))
            p.drawRect(local_prev)

        # Current drag rect
        if self.start_pos and self.cur_pos:
            sel = QRect(self.start_pos, self.cur_pos).normalized()
            p.setCompositionMode(QPainter.CompositionMode.CompositionMode_Clear)
            p.fillRect(sel, Qt.GlobalColor.transparent)
            p.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver)
            p.setPen(QPen(QColor("#3B82F6"), 2))
            p.setBrush(QColor(59, 130, 246, 30))
            p.drawRect(sel)

        # Hint pill on primary/cursor screen
        scr = QGuiApplication.screenAt(QCursor.pos()) or QGuiApplication.primaryScreen()
        sg = scr.geometry()
        hint_pos = self.mapFromGlobal(QPoint(sg.center().x() - 200, sg.top() + 28))
        pill = QRect(hint_pos.x(), hint_pos.y(), 400, 34)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(20, 22, 29, 220))
        p.drawRoundedRect(pill, 8, 8)
        p.setPen(QColor("#FFFFFF"))
        p.setFont(QFont("Segoe UI", 10))
        p.drawText(pill, Qt.AlignmentFlag.AlignCenter, self.hint_text)
        p.end()

    def mousePressEvent(self, event):
        if event.button() == Qt.MouseButton.RightButton:
            self.close()
            self.cancelled.emit()
            return
        if event.button() == Qt.MouseButton.LeftButton:
            self.start_pos = event.position().toPoint()
            self.cur_pos = self.start_pos
            self.update()

    def mouseMoveEvent(self, event):
        if self.start_pos:
            self.cur_pos = event.position().toPoint()
            self.update()

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton and self.start_pos:
            sel_local = QRect(self.start_pos, event.position().toPoint()).normalized()
            global_tl = self.mapToGlobal(sel_local.topLeft())
            global_rect = QRect(global_tl, sel_local.size())
            self.close()
            if global_rect.width() >= 12 and global_rect.height() >= 10:
                self.regionSelected.emit(global_rect)
            else:
                self.cancelled.emit()

    def keyPressEvent(self, event):
        if event.key() == Qt.Key.Key_Escape:
            self.close()
            self.cancelled.emit()


# ==================== CLICK-THROUGH TRANSLATION OVERLAY ====================
class TranslationOverlay(QWidget):
    def __init__(self, items: list[dict], cfg: dict, border_rect: QRect | None = None):
        super().__init__()
        self.items = items
        self.cfg = cfg
        self.border_rect = border_rect

        self.setWindowFlags(
            Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.Tool
            | Qt.WindowType.WindowTransparentForInput
            | Qt.WindowType.WindowDoesNotAcceptFocus
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)

        vgeo = QRect()
        for s in QGuiApplication.screens():
            vgeo = vgeo.united(s.geometry())
        self.setGeometry(vgeo)

    def showEvent(self, event):
        super().showEvent(event)
        hwnd = int(self.winId())
        style = user32.GetWindowLongW(hwnd, GWL_EXSTYLE)
        user32.SetWindowLongW(
            hwnd,
            GWL_EXSTYLE,
            style | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW,
        )

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)

        # Draw subtle dashed region border if region mode
        if self.border_rect:
            local_b = QRect(self.mapFromGlobal(self.border_rect.topLeft()), self.border_rect.size())
            p.setPen(QPen(QColor(59, 130, 246, 180), 1.5, Qt.PenStyle.DashLine))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawRect(local_b)

        bg = QColor(self.cfg["bg_color"])
        bg.setAlpha(int(255 * self.cfg["bg_opacity"] / 100))
        fg = QColor(self.cfg["text_color"])
        base_pt = int(self.cfg["font_size"])
        auto_font = bool(self.cfg["auto_font"])
        offset_mode = self.cfg.get("offset_mode", "center")

        for item in self.items:
            r: QRect = item["rect"]
            txt: str = item["text"]
            local_tl = self.mapFromGlobal(r.topLeft())
            box = QRect(local_tl, r.size())

            pt = max(8, min(28, int(r.height() * 0.68))) if auto_font else base_pt
            font = QFont("Segoe UI", pt)
            p.setFont(font)
            fm = QFontMetrics(font)
            text_w = fm.horizontalAdvance(txt) + 12
            text_h = max(box.height(), fm.height() + 6)

            draw_x = box.x()
            if offset_mode == "up":
                draw_y = box.y() - text_h - 2
            elif offset_mode == "down":
                draw_y = box.bottom() + 2
            else:
                draw_y = box.y() + (box.height() - text_h) // 2

            draw_rect = QRect(draw_x, draw_y, max(box.width(), text_w), text_h)

            # Clamp inside overlay canvas
            if draw_rect.right() > self.width() - 4:
                draw_rect.moveRight(self.width() - 4)
            if draw_rect.top() < 4:
                draw_rect.moveTop(4)

            p.setPen(QPen(QColor(255, 255, 255, 35), 1))
            p.setBrush(QBrush(bg))
            p.drawRoundedRect(draw_rect, 4, 4)

            p.setPen(fg)
            p.drawText(draw_rect.adjusted(6, 0, -6, 0), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, txt)
        p.end()


# ==================== FLOATING COPY / NEW AREA BAR ====================
class ActionBar(QWidget):
    copyClicked = pyqtSignal()
    newAreaClicked = pyqtSignal()

    def __init__(self, copy_label: str, new_area_label: str | None, anchor_rect: QRect, is_region: bool):
        super().__init__()
        self.setWindowFlags(
            Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.Tool
            | Qt.WindowType.WindowDoesNotAcceptFocus
        )
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)
        self.setStyleSheet("""
            QWidget {
                background-color: #1E2028;
                border: 1px solid #3B82F6;
                border-radius: 6px;
            }
            QPushButton {
                background-color: #2A2D3A;
                color: #FFFFFF;
                border: none;
                border-radius: 4px;
                padding: 5px 10px;
                font-family: 'Segoe UI';
                font-size: 11px;
                font-weight: 600;
            }
            QPushButton:hover { background-color: #3B82F6; }
        """)

        layout = QHBoxLayout(self)
        layout.setContentsMargins(6, 5, 6, 5)
        layout.setSpacing(6)

        btn_copy = QPushButton(f"📋 {copy_label}")
        btn_copy.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_copy.clicked.connect(self.copyClicked.emit)
        layout.addWidget(btn_copy)

        if is_region and new_area_label:
            btn_new = QPushButton(f"✂ {new_area_label}")
            btn_new.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_new.clicked.connect(self.newAreaClicked.emit)
            layout.addWidget(btn_new)

        self.adjustSize()

        scr = QGuiApplication.screenAt(anchor_rect.bottomRight()) or QGuiApplication.primaryScreen()
        sg = scr.availableGeometry()

        if is_region:
            x = anchor_rect.right() - self.width()
            y = anchor_rect.bottom() + 6
            if y + self.height() > sg.bottom():
                y = anchor_rect.top() - self.height() - 6
        else:
            # Bottom-right near the system clock
            x = sg.right() - self.width() - 14
            y = sg.bottom() - self.height() - 14

        x = max(sg.left() + 6, min(x, sg.right() - self.width() - 6))
        y = max(sg.top() + 6, min(y, sg.bottom() - self.height() - 6))
        self.move(x, y)

    def contains_physical_point(self, px: int, py: int) -> bool:
        rect = ctypes.wintypes.RECT()
        user32.GetWindowRect(int(self.winId()), ctypes.byref(rect))
        return rect.left <= px <= rect.right and rect.top <= py <= rect.bottom


# ==================== MAIN APPLICATION WINDOW ====================
class MainWindow(QMainWindow):
    hotkeyTriggered = pyqtSignal(int)
    dismissSignal = pyqtSignal()

    def __init__(self):
        super().__init__()
        self.cfg = load_config()
        self.installed_ocr = get_installed_ocr_languages()

        self.overlay: TranslationOverlay | None = None
        self.action_bar: ActionBar | None = None
        self.selector: RegionSelector | None = None
        self.worker: TranslationWorker | None = None
        self.last_translated_text = ""
        self.overlay_is_region = False
        self.overlay_shown_at = 0.0

        self.mouse_listener = None
        self.key_listener = None
        self.tray_notified = False
        self.force_quit = False

        self.setWindowIcon(make_app_icon())
        self.setFixedWidth(500)
        self._apply_dark_theme()
        self._build_ui()
        self._build_tray()
        self._apply_translations()
        self._load_values_to_ui()

        self.hotkeyTriggered.connect(self._on_hotkey_id)
        self.dismissSignal.connect(self.hide_overlay)

        self.hk_filter = WinHotkeyFilter(lambda hk_id: self.hotkeyTriggered.emit(hk_id))
        QApplication.instance().installNativeEventFilter(self.hk_filter)
        self._register_all_hotkeys()

        # Single-instance listener so second .exe launch brings window up
        self.ipc_server = QLocalServer(self)
        QLocalServer.removeServer(SINGLE_INSTANCE_KEY)
        self.ipc_server.listen(SINGLE_INSTANCE_KEY)
        self.ipc_server.newConnection.connect(self._on_second_instance)

    def _tr(self, key: str) -> str:
        lang = self.cfg.get("ui_lang", "ru")
        return UI_STRINGS.get(lang, UI_STRINGS["ru"]).get(key, key)

    def _apply_dark_theme(self):
        self.setStyleSheet("""
            QMainWindow, QWidget {
                background-color: #1E1E24;
                color: #F3F4F6;
                font-family: 'Segoe UI';
                font-size: 12px;
            }
            QGroupBox {
                background-color: #26262F;
                border: 1px solid #353542;
                border-radius: 8px;
                margin-top: 14px;
                padding: 12px 10px 10px 10px;
                font-weight: 600;
                color: #93C5FD;
            }
            QGroupBox::title {
                subcontrol-origin: margin;
                left: 12px;
                padding: 0 6px;
            }
            QComboBox, QSpinBox, QLineEdit {
                background-color: #18181E;
                border: 1px solid #3F3F50;
                border-radius: 5px;
                padding: 5px 8px;
                color: #FFFFFF;
                min-height: 20px;
            }
            QComboBox:hover, QSpinBox:hover, QLineEdit:hover {
                border-color: #3B82F6;
            }
            QLineEdit[recording="true"] {
                border: 2px solid #3B82F6;
                background-color: #1E293B;
                color: #93C5FD;
            }
            QPushButton {
                background-color: #32323F;
                border: 1px solid #454558;
                border-radius: 6px;
                padding: 7px 14px;
                color: #FFFFFF;
                font-weight: 600;
            }
            QPushButton:hover { background-color: #3E3E4F; border-color: #3B82F6; }
            QPushButton#PrimaryBtn { background-color: #2563EB; border: none; }
            QPushButton#PrimaryBtn:hover { background-color: #3B82F6; }
            QPushButton#DangerBtn { background-color: #3F2429; border-color: #7F1D1D; }
            QPushButton#DangerBtn:hover { background-color: #991B1B; }
            QCheckBox { spacing: 8px; }
            QSlider::groove:horizontal {
                height: 6px; background: #18181E; border-radius: 3px;
            }
            QSlider::handle:horizontal {
                background: #3B82F6; width: 14px; margin: -4px 0; border-radius: 7px;
            }
        """)

    def _build_ui(self):
        central = QWidget()
        self.setCentralWidget(central)
        root = QVBoxLayout(central)
        root.setContentsMargins(14, 12, 14, 14)
        root.setSpacing(8)

        # Top status + UI language bar
        top_bar = QHBoxLayout()
        self.lbl_status = QLabel()
        self.lbl_status.setStyleSheet("color: #4ADE80; font-weight: 600;")
        top_bar.addWidget(self.lbl_status, 1)

        self.lbl_ui_lang = QLabel()
        self.cmb_ui_lang = QComboBox()
        for code, name in UI_LANG_LIST:
            self.cmb_ui_lang.addItem(name, code)
        self.cmb_ui_lang.currentIndexChanged.connect(self._on_ui_lang_changed)
        top_bar.addWidget(self.lbl_ui_lang)
        top_bar.addWidget(self.cmb_ui_lang)
        root.addLayout(top_bar)

        # Group 1: Languages
        self.grp_langs = QGroupBox()
        g1 = QGridLayout(self.grp_langs)
        self.lbl_src = QLabel()
        self.cmb_src = QComboBox()
        self.lbl_tgt = QLabel()
        self.cmb_tgt = QComboBox()
        for code, name in TARGET_LANGUAGES:
            self.cmb_tgt.addItem(name, code)
        self.cmb_src.currentIndexChanged.connect(self._save_from_ui)
        self.cmb_tgt.currentIndexChanged.connect(self._save_from_ui)
        g1.addWidget(self.lbl_src, 0, 0)
        g1.addWidget(self.cmb_src, 0, 1)
        g1.addWidget(self.lbl_tgt, 1, 0)
        g1.addWidget(self.cmb_tgt, 1, 1)
        g1.setColumnStretch(1, 1)
        root.addWidget(self.grp_langs)

        # Group 2: Hotkeys
        self.grp_hk = QGroupBox()
        g2 = QGridLayout(self.grp_hk)
        self.lbl_hk_full = QLabel()
        self.edit_hk_full = HotkeyEdit(self.cfg["hotkey_full"], "")
        self.lbl_cap_mode = QLabel()
        self.cmb_cap_mode = QComboBox()
        self.lbl_hk_region = QLabel()
        self.edit_hk_region = HotkeyEdit(self.cfg["hotkey_region"], "")
        self.lbl_hk_new = QLabel()
        self.edit_hk_new = HotkeyEdit(self.cfg["hotkey_new_region"], "")

        self.edit_hk_full.hotkeyChanged.connect(lambda hk: self._update_hotkey("hotkey_full", hk))
        self.edit_hk_region.hotkeyChanged.connect(lambda hk: self._update_hotkey("hotkey_region", hk))
        self.edit_hk_new.hotkeyChanged.connect(lambda hk: self._update_hotkey("hotkey_new_region", hk))
        self.cmb_cap_mode.currentIndexChanged.connect(self._save_from_ui)

        g2.addWidget(self.lbl_hk_full, 0, 0)
        g2.addWidget(self.edit_hk_full, 0, 1)
        g2.addWidget(self.lbl_cap_mode, 1, 0)
        g2.addWidget(self.cmb_cap_mode, 1, 1)
        g2.addWidget(self.lbl_hk_region, 2, 0)
        g2.addWidget(self.edit_hk_region, 2, 1)
        g2.addWidget(self.lbl_hk_new, 3, 0)
        g2.addWidget(self.edit_hk_new, 3, 1)
        g2.setColumnStretch(1, 1)
        root.addWidget(self.grp_hk)

        # Group 3: Style
        self.grp_style = QGroupBox()
        g3 = QGridLayout(self.grp_style)
        self.lbl_font = QLabel()
        font_row = QHBoxLayout()
        self.spin_font = QSpinBox()
        self.spin_font.setRange(8, 36)
        self.chk_auto_font = QCheckBox()
        self.spin_font.valueChanged.connect(self._save_from_ui)
        self.chk_auto_font.toggled.connect(self._on_auto_font_toggled)
        font_row.addWidget(self.spin_font)
        font_row.addWidget(self.chk_auto_font)
        font_row.addStretch()

        self.btn_text_color = QPushButton()
        self.btn_bg_color = QPushButton()
        self.btn_text_color.clicked.connect(lambda: self._pick_color("text_color"))
        self.btn_bg_color.clicked.connect(lambda: self._pick_color("bg_color"))
        color_row = QHBoxLayout()
        color_row.addWidget(self.btn_text_color)
        color_row.addWidget(self.btn_bg_color)

        self.lbl_opacity = QLabel()
        op_row = QHBoxLayout()
        self.slider_opacity = QSlider(Qt.Orientation.Horizontal)
        self.slider_opacity.setRange(30, 100)
        self.lbl_opacity_val = QLabel("88%")
        self.slider_opacity.valueChanged.connect(self._on_opacity_changed)
        op_row.addWidget(self.slider_opacity, 1)
        op_row.addWidget(self.lbl_opacity_val)

        self.lbl_offset = QLabel()
        self.cmb_offset = QComboBox()
        self.cmb_offset.currentIndexChanged.connect(self._save_from_ui)

        g3.addWidget(self.lbl_font, 0, 0)
        g3.addLayout(font_row, 0, 1)
        g3.addLayout(color_row, 1, 0, 1, 2)
        g3.addWidget(self.lbl_opacity, 2, 0)
        g3.addLayout(op_row, 2, 1)
        g3.addWidget(self.lbl_offset, 3, 0)
        g3.addWidget(self.cmb_offset, 3, 1)
        root.addWidget(self.grp_style)

        # Group 4: System
        self.grp_sys = QGroupBox()
        g4 = QVBoxLayout(self.grp_sys)
        self.chk_minimized = QCheckBox()
        self.chk_autostart = QCheckBox()
        self.chk_minimized.toggled.connect(self._save_from_ui)
        self.chk_autostart.toggled.connect(self._on_autostart_toggled)
        g4.addWidget(self.chk_minimized)
        g4.addWidget(self.chk_autostart)
        root.addWidget(self.grp_sys)

        # Bottom buttons
        bot = QHBoxLayout()
        self.btn_preview = QPushButton()
        self.btn_preview.setObjectName("PrimaryBtn")
        self.btn_preview.clicked.connect(self.show_preview)

        self.btn_tray = QPushButton()
        self.btn_tray.clicked.connect(self.minimize_to_tray)

        self.btn_exit = QPushButton()
        self.btn_exit.setObjectName("DangerBtn")
        self.btn_exit.clicked.connect(self.quit_app)

        bot.addWidget(self.btn_preview)
        bot.addWidget(self.btn_tray)
        bot.addWidget(self.btn_exit)
        root.addLayout(bot)

    def _build_tray(self):
        self.tray = QSystemTrayIcon(make_app_icon(), self)
        self.tray_menu = QMenu()
        self.act_open = QAction(self)
        self.act_full = QAction(self)
        self.act_region = QAction(self)
        self.act_new_region = QAction(self)
        self.act_exit = QAction(self)

        self.act_open.triggered.connect(self.restore_window)
        self.act_full.triggered.connect(self.trigger_full_translate)
        self.act_region.triggered.connect(self.trigger_region_translate)
        self.act_new_region.triggered.connect(self.trigger_new_region)
        self.act_exit.triggered.connect(self.quit_app)

        self.tray_menu.addAction(self.act_open)
        self.tray_menu.addSeparator()
        self.tray_menu.addAction(self.act_full)
        self.tray_menu.addAction(self.act_region)
        self.tray_menu.addAction(self.act_new_region)
        self.tray_menu.addSeparator()
        self.tray_menu.addAction(self.act_exit)

        self.tray.setContextMenu(self.tray_menu)
        self.tray.activated.connect(self._on_tray_activated)
        self.tray.show()

    def _apply_translations(self):
        self.setWindowTitle(self._tr("title"))
        if self.installed_ocr:
            short_langs = ", ".join(t.split("-")[0].upper() for t in self.installed_ocr[:5])
            self.lbl_status.setText(self._tr("status_ready").format(langs=short_langs))
            self.lbl_status.setStyleSheet("color: #4ADE80; font-weight: 600;")
        else:
            self.lbl_status.setText(self._tr("status_no_ocr"))
            self.lbl_status.setStyleSheet("color: #F87171; font-weight: 600;")

        self.lbl_ui_lang.setText(self._tr("ui_lang"))
        self.grp_langs.setTitle(self._tr("grp_langs"))
        self.lbl_src.setText(self._tr("src_lang"))
        self.lbl_tgt.setText(self._tr("tgt_lang"))

        # Populate source languages with installed indicator
        cur_src = self.cfg.get("source_lang", "auto")
        self.cmb_src.blockSignals(True)
        self.cmb_src.clear()
        for code, name, _, _ in SOURCE_LANGUAGES:
            if code == "auto":
                self.cmb_src.addItem(self._tr("auto_ocr"), code)
            else:
                has_pack = resolve_ocr_tag(code, self.installed_ocr) is not None
                prefix = "● " if has_pack else "○ "
                self.cmb_src.addItem(prefix + name, code)
        idx = self.cmb_src.findData(cur_src)
        self.cmb_src.setCurrentIndex(max(0, idx))
        self.cmb_src.blockSignals(False)

        self.grp_hk.setTitle(self._tr("grp_hotkeys"))
        self.lbl_hk_full.setText(self._tr("hk_full"))
        self.lbl_cap_mode.setText(self._tr("capture_mode"))
        self.lbl_hk_region.setText(self._tr("hk_region"))
        self.lbl_hk_new.setText(self._tr("hk_new_region"))

        for ed in (self.edit_hk_full, self.edit_hk_region, self.edit_hk_new):
            ed.set_prompt_text(self._tr("press_keys"))

        cur_mode = self.cfg.get("capture_mode", "window")
        self.cmb_cap_mode.blockSignals(True)
        self.cmb_cap_mode.clear()
        self.cmb_cap_mode.addItem(self._tr("mode_window"), "window")
        self.cmb_cap_mode.addItem(self._tr("mode_screen"), "screen")
        self.cmb_cap_mode.setCurrentIndex(max(0, self.cmb_cap_mode.findData(cur_mode)))
        self.cmb_cap_mode.blockSignals(False)

        self.grp_style.setTitle(self._tr("grp_style"))
        self.lbl_font.setText(self._tr("font_size"))
        self.chk_auto_font.setText(self._tr("auto_font"))
        self.lbl_opacity.setText(self._tr("opacity"))
        self.lbl_offset.setText(self._tr("offset"))
        self._refresh_color_buttons()

        cur_off = self.cfg.get("offset_mode", "center")
        self.cmb_offset.blockSignals(True)
        self.cmb_offset.clear()
        self.cmb_offset.addItem(self._tr("offset_center"), "center")
        self.cmb_offset.addItem(self._tr("offset_up"), "up")
        self.cmb_offset.addItem(self._tr("offset_down"), "down")
        self.cmb_offset.setCurrentIndex(max(0, self.cmb_offset.findData(cur_off)))
        self.cmb_offset.blockSignals(False)

        self.grp_sys.setTitle(self._tr("grp_sys"))
        self.chk_minimized.setText(self._tr("start_minimized"))
        self.chk_autostart.setText(self._tr("autostart"))

        self.btn_preview.setText(self._tr("btn_preview"))
        self.btn_tray.setText(self._tr("btn_tray"))
        self.btn_exit.setText(self._tr("btn_exit"))

        self.act_open.setText(self._tr("tray_open"))
        self.act_full.setText(f"{self._tr('tray_full')} ({self.cfg['hotkey_full']['label']})")
        self.act_region.setText(f"{self._tr('tray_region')} ({self.cfg['hotkey_region']['label']})")
        self.act_new_region.setText(f"{self._tr('tray_new_region')} ({self.cfg['hotkey_new_region']['label']})")
        self.act_exit.setText(self._tr("tray_exit"))

    def _refresh_color_buttons(self):
        tc = self.cfg["text_color"]
        bc = self.cfg["bg_color"]
        self.btn_text_color.setText(f"■ {self._tr('text_color')}: {tc}")
        self.btn_bg_color.setText(f"■ {self._tr('bg_color')}: {bc}")

    def _load_values_to_ui(self):
        self.cmb_ui_lang.blockSignals(True)
        self.cmb_ui_lang.setCurrentIndex(max(0, self.cmb_ui_lang.findData(self.cfg["ui_lang"])))
        self.cmb_ui_lang.blockSignals(False)

        self.cmb_tgt.blockSignals(True)
        self.cmb_tgt.setCurrentIndex(max(0, self.cmb_tgt.findData(self.cfg["target_lang"])))
        self.cmb_tgt.blockSignals(False)

        self.spin_font.blockSignals(True)
        self.spin_font.setValue(int(self.cfg["font_size"]))
        self.spin_font.setEnabled(not self.cfg["auto_font"])
        self.spin_font.blockSignals(False)

        self.chk_auto_font.blockSignals(True)
        self.chk_auto_font.setChecked(bool(self.cfg["auto_font"]))
        self.chk_auto_font.blockSignals(False)

        self.slider_opacity.blockSignals(True)
        self.slider_opacity.setValue(int(self.cfg["bg_opacity"]))
        self.lbl_opacity_val.setText(f"{self.cfg['bg_opacity']}%")
        self.slider_opacity.blockSignals(False)

        self.chk_minimized.blockSignals(True)
        self.chk_minimized.setChecked(bool(self.cfg["start_minimized"]))
        self.chk_minimized.blockSignals(False)

        self.chk_autostart.blockSignals(True)
        self.chk_autostart.setChecked(bool(self.cfg["autostart"]))
        self.chk_autostart.blockSignals(False)

    def _on_ui_lang_changed(self):
        self.cfg["ui_lang"] = self.cmb_ui_lang.currentData()
        save_config(self.cfg)
        self._apply_translations()

    def _on_auto_font_toggled(self, checked: bool):
        self.spin_font.setEnabled(not checked)
        self._save_from_ui()

    def _on_opacity_changed(self, val: int):
        self.lbl_opacity_val.setText(f"{val}%")
        self._save_from_ui()

    def _on_autostart_toggled(self, checked: bool):
        self.cfg["autostart"] = checked
        set_windows_autostart(checked)
        save_config(self.cfg)

    def _pick_color(self, key: str):
        col = QColorDialog.getColor(QColor(self.cfg[key]), self)
        if col.isValid():
            self.cfg[key] = col.name().upper()
            self._refresh_color_buttons()
            save_config(self.cfg)

    def _save_from_ui(self):
        self.cfg["source_lang"] = self.cmb_src.currentData() or "auto"
        self.cfg["target_lang"] = self.cmb_tgt.currentData() or "ru"
        self.cfg["capture_mode"] = self.cmb_cap_mode.currentData() or "window"
        self.cfg["font_size"] = self.spin_font.value()
        self.cfg["auto_font"] = self.chk_auto_font.isChecked()
        self.cfg["bg_opacity"] = self.slider_opacity.value()
        self.cfg["offset_mode"] = self.cmb_offset.currentData() or "center"
        self.cfg["start_minimized"] = self.chk_minimized.isChecked()
        save_config(self.cfg)

    # ==================== GLOBAL HOTKEYS ====================
    def _unregister_all_hotkeys(self):
        for hk_id in (1, 2, 3):
            user32.UnregisterHotKey(None, hk_id)

    def _register_all_hotkeys(self):
        self._unregister_all_hotkeys()
        mapping = [
            (1, self.cfg["hotkey_full"]),
            (2, self.cfg["hotkey_region"]),
            (3, self.cfg["hotkey_new_region"]),
        ]
        for hk_id, hk in mapping:
            user32.RegisterHotKey(None, hk_id, hk["mods"] | MOD_NOREPEAT, hk["vk"])

    def _update_hotkey(self, key: str, hk: dict):
        self.cfg[key] = hk
        save_config(self.cfg)
        self._register_all_hotkeys()
        self._apply_translations()

    def _on_hotkey_id(self, hk_id: int):
        if hk_id == 1:
            self.trigger_full_translate()
        elif hk_id == 2:
            # Pressing Ctrl+Shift+L again while region overlay is open lets you pick a new area!
            if self.overlay is not None and self.overlay_is_region:
                self.trigger_new_region()
            else:
                self.trigger_region_translate()
        elif hk_id == 3:
            self.trigger_new_region()

    # ==================== TRANSLATION PIPELINE ====================
    def trigger_full_translate(self):
        self.hide_overlay()
        if self.cfg.get("capture_mode") == "window":
            rect = get_active_window_logical_rect(int(self.winId()))
        else:
            scr = QGuiApplication.screenAt(QCursor.pos()) or QGuiApplication.primaryScreen()
            rect = scr.geometry()
        self._start_capture_and_translate(rect, is_region=False)

    def trigger_region_translate(self):
        self.hide_overlay()
        saved = self.cfg.get("last_region")
        if saved and len(saved) == 4:
            rect = QRect(saved[0], saved[1], saved[2], saved[3])
            if rect.width() >= 12 and rect.height() >= 10:
                self._start_capture_and_translate(rect, is_region=True)
                return
        self.trigger_new_region()

    def trigger_new_region(self):
        self.hide_overlay()
        if self.selector:
            self.selector.close()
        prev = None
        saved = self.cfg.get("last_region")
        if saved and len(saved) == 4:
            prev = QRect(saved[0], saved[1], saved[2], saved[3])
        self.selector = RegionSelector(self._tr("select_hint"), prev_region=prev)
        self.selector.regionSelected.connect(self._on_region_chosen)
        self.selector.show()
        self.selector.activateWindow()

    def _on_region_chosen(self, rect: QRect):
        self.cfg["last_region"] = [rect.x(), rect.y(), rect.width(), rect.height()]
        save_config(self.cfg)
        # Wait 80ms for selector dimming to disappear before capturing pixels
        QTimer.singleShot(80, lambda: self._start_capture_and_translate(rect, is_region=True))

    def _start_capture_and_translate(self, rect: QRect, is_region: bool):
        pil_img, clipped = capture_logical_rect(rect)
        if pil_img is None:
            return
        self.lbl_status.setText(self._tr("status_translating"))
        self.worker = TranslationWorker(
            pil_img=pil_img,
            capture_rect=clipped,
            source_lang=self.cfg["source_lang"],
            target_lang=self.cfg["target_lang"],
            installed_ocr=self.installed_ocr,
            is_region=is_region,
            ui_lang=self.cfg["ui_lang"],
        )
        self.worker.finished.connect(self._on_translation_done)
        self.worker.start()

    def _on_translation_done(self, items: list, err: str, capture_rect: QRect, is_region: bool):
        self._apply_translations()
        if err:
            self.tray.showMessage(self._tr("title"), err, QSystemTrayIcon.MessageIcon.Information, 2500)
            return
        self._show_overlay(items, capture_rect, is_region)

    def show_preview(self):
        self.hide_overlay()
        scr = QGuiApplication.screenAt(self.geometry().center()) or QGuiApplication.primaryScreen()
        c = scr.geometry().center()
        items = [
            {"rect": QRect(c.x() - 180, c.y() - 50, 360, 32), "orig": "", "text": self._tr("preview_sample_1")},
            {"rect": QRect(c.x() - 220, c.y() + 6, 440, 28), "orig": "", "text": self._tr("preview_sample_2")},
        ]
        self._show_overlay(items, QRect(c.x() - 240, c.y() - 70, 480, 125), is_region=True)

    def _show_overlay(self, items: list[dict], capture_rect: QRect, is_region: bool):
        self.hide_overlay()
        self.last_translated_text = "\n".join(i["text"] for i in items)
        self.overlay_is_region = is_region
        self.overlay_shown_at = time.monotonic()

        self.overlay = TranslationOverlay(items, self.cfg, border_rect=capture_rect if is_region else None)
        self.overlay.show()

        self.action_bar = ActionBar(
            copy_label=self._tr("btn_copy"),
            new_area_label=self._tr("btn_new_area") if is_region else None,
            anchor_rect=capture_rect,
            is_region=is_region,
        )
        self.action_bar.copyClicked.connect(self._copy_and_hide)
        self.action_bar.newAreaClicked.connect(self.trigger_new_region)
        self.action_bar.show()

        self._start_dismiss_listeners()

    def _copy_and_hide(self):
        if self.last_translated_text:
            QApplication.clipboard().setText(self.last_translated_text)
        self.hide_overlay()

    def _start_dismiss_listeners(self):
        self._stop_dismiss_listeners()

        def on_click(x, y, button, pressed):
            if not pressed:
                return
            if time.monotonic() - self.overlay_shown_at < 0.25:
                return
            if self.action_bar and self.action_bar.contains_physical_point(int(x), int(y)):
                return
            self.dismissSignal.emit()

        def on_press(key):
            if time.monotonic() - self.overlay_shown_at < 0.35:
                return
            # Ignore bare modifiers so user can press another hotkey cleanly
            if key in (
                pynput_keyboard.Key.ctrl, pynput_keyboard.Key.ctrl_l, pynput_keyboard.Key.ctrl_r,
                pynput_keyboard.Key.shift, pynput_keyboard.Key.shift_l, pynput_keyboard.Key.shift_r,
                pynput_keyboard.Key.alt, pynput_keyboard.Key.alt_l, pynput_keyboard.Key.alt_r,
                pynput_keyboard.Key.alt_gr,
            ):
                return
            self.dismissSignal.emit()

        self.mouse_listener = pynput_mouse.Listener(on_click=on_click)
        self.key_listener = pynput_keyboard.Listener(on_press=on_press)
        self.mouse_listener.start()
        self.key_listener.start()

    def _stop_dismiss_listeners(self):
        if self.mouse_listener:
            try:
                self.mouse_listener.stop()
            except Exception:
                pass
            self.mouse_listener = None
        if self.key_listener:
            try:
                self.key_listener.stop()
            except Exception:
                pass
            self.key_listener = None

    def hide_overlay(self):
        self._stop_dismiss_listeners()
        if self.overlay:
            self.overlay.close()
            self.overlay.deleteLater()
            self.overlay = None
        if self.action_bar:
            self.action_bar.close()
            self.action_bar.deleteLater()
            self.action_bar = None

    # ==================== WINDOW / TRAY LIFECYCLE ====================
    def _on_second_instance(self):
        sock = self.ipc_server.nextPendingConnection()
        if sock:
            sock.close()
        self.restore_window()

    def _on_tray_activated(self, reason):
        if reason in (QSystemTrayIcon.ActivationReason.Trigger, QSystemTrayIcon.ActivationReason.DoubleClick):
            self.restore_window()

    def restore_window(self):
        self.showNormal()
        self.raise_()
        self.activateWindow()

    def minimize_to_tray(self):
        self.hide()
        if not self.tray_notified:
            self.tray.showMessage(
                self._tr("title"),
                self._tr("tray_minimized_msg"),
                QSystemTrayIcon.MessageIcon.Information,
                2500,
            )
            self.tray_notified = True

    def closeEvent(self, event):
        if self.force_quit:
            self.hide_overlay()
            self._unregister_all_hotkeys()
            self.tray.hide()
            event.accept()
        else:
            event.ignore()
            self.minimize_to_tray()

    def quit_app(self):
        self.force_quit = True
        self.close()
        QApplication.quit()


def main():
    app = QApplication(sys.argv)
    app.setQuitOnLastWindowClosed(False)

    # Check if already running -> bring existing window to front
    socket = QLocalSocket()
    socket.connectToServer(SINGLE_INSTANCE_KEY)
    if socket.waitForConnected(250):
        socket.disconnectFromServer()
        sys.exit(0)

    win = MainWindow()
    if not win.cfg.get("start_minimized", False):
        win.show()

    sys.exit(app.exec())


if __name__ == "__main__":
    main()
