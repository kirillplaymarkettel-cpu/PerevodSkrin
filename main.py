import sys
import asyncio
import keyboard
import mss
from PIL import Image
from PyQt6.QtWidgets import QApplication, QWidget, QLabel, QVBoxLayout
from PyQt6.QtCore import Qt, QRect, pyqtSignal, QObject
from PyQt6.QtGui import QPainter, QColor, QPen, QFont
import winocr
from deep_translator import GoogleTranslator


class HotkeyBridge(QObject):
    triggered = pyqtSignal()


class ResultPopup(QWidget):
    def __init__(self, text: str, x: int, y: int):
        super().__init__()
        self.setWindowFlags(
            Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.Tool
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)

        layout = QVBoxLayout()
        label = QLabel(text)
        label.setWordWrap(True)
        label.setFont(QFont("Segoe UI", 11))
        label.setStyleSheet(
            "background-color: rgba(25, 25, 30, 235);"
            "color: #FFFFFF;"
            "padding: 12px 16px;"
            "border-radius: 8px;"
            "border: 1px solid #4A90E2;"
        )
        label.setMaximumWidth(480)
        layout.addWidget(label)
        self.setLayout(layout)

        self.adjustSize()
        self.move(max(10, x), max(10, y + 10))
        self.show()

    def mousePressEvent(self, event):
        self.close()

    def keyPressEvent(self, event):
        if event.key() == Qt.Key.Key_Escape:
            self.close()


class SnipOverlay(QWidget):
    def __init__(self):
        super().__init__()
        self.setWindowFlags(
            Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.WindowStaysOnTopHint
            | Qt.WindowType.Tool
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground)
        self.setCursor(Qt.CursorShape.CrossCursor)

        screen = QApplication.primaryScreen().virtualGeometry()
        self.setGeometry(screen)

        self.start_pos = None
        self.end_pos = None
        self.popup = None

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.fillRect(self.rect(), QColor(0, 0, 0, 100))

        if self.start_pos and self.end_pos:
            rect = QRect(self.start_pos, self.end_pos).normalized()
            painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Clear)
            painter.fillRect(rect, Qt.GlobalColor.transparent)
            painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver)
            painter.setPen(QPen(QColor(74, 144, 226), 2))
            painter.drawRect(rect)

    def mousePressEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self.start_pos = event.pos()
            self.end_pos = self.start_pos
            self.update()
        elif event.button() == Qt.MouseButton.RightButton:
            self.hide()

    def mouseMoveEvent(self, event):
        if self.start_pos:
            self.end_pos = event.pos()
            self.update()

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton and self.start_pos and self.end_pos:
            rect = QRect(self.start_pos, self.end_pos).normalized()
            self.start_pos = None
            self.end_pos = None
            self.hide()
            QApplication.processEvents()

            if rect.width() > 10 and rect.height() > 10:
                self.capture_and_translate(rect)

    def keyPressEvent(self, event):
        if event.key() == Qt.Key.Key_Escape:
            self.start_pos = None
            self.end_pos = None
            self.hide()

    def capture_and_translate(self, rect: QRect):
        with mss.mss() as sct:
            monitor = {
                "left": rect.x(),
                "top": rect.y(),
                "width": rect.width(),
                "height": rect.height(),
            }
            sct_img = sct.grab(monitor)
            img = Image.frombytes("RGB", sct_img.size, sct_img.bgra, "raw", "BGRX")

        try:
            loop = asyncio.new_event_loop()
            asyncio.set_event_loop(loop)
            ocr_result = loop.run_until_complete(winocr.recognize_pil(img, lang="en"))
            loop.close()

            extracted = ocr_result.text.strip()
            if not extracted:
                output = "Текст не распознан."
            else:
                translated = GoogleTranslator(source="auto", target="ru").translate(extracted)
                output = translated
        except Exception as e:
            output = f"Ошибка: {e}"

        if self.popup:
            self.popup.close()
        self.popup = ResultPopup(output, rect.x(), rect.y() + rect.height())


def main():
    app = QApplication(sys.argv)
    app.setQuitOnLastWindowClosed(False)

    overlay = SnipOverlay()
    bridge = HotkeyBridge()
    bridge.triggered.connect(overlay.show)

    keyboard.add_hotkey("alt+q", bridge.triggered.emit)

    sys.exit(app.exec())


if __name__ == "__main__":
    main()
