"""Simple line icons drawn by Qt, independent of old Windows stock artwork."""
from PySide6.QtCore import Qt, QRectF, QPointF
from PySide6.QtGui import QIcon, QPixmap, QPainter, QPen, QColor, QPainterPath, QPolygonF


def icon(name, color='#8b8fa3'):
    pixmap = QPixmap(32, 32)
    pixmap.fill(Qt.GlobalColor.transparent)
    painter = QPainter(pixmap)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    painter.setPen(QPen(QColor(color), 2.0, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
    if name == 'home':
        path = QPainterPath()
        path.moveTo(5, 14); path.lineTo(16, 5); path.lineTo(27, 14)
        painter.drawPath(path)
        painter.drawRoundedRect(QRectF(8, 14, 16, 13), 2, 2)
        painter.drawLine(14, 27, 14, 20); painter.drawLine(18, 20, 18, 27)
    elif name == 'cloud':
        path = QPainterPath()
        path.moveTo(9, 25)
        path.cubicTo(3, 25, 3, 16, 9, 16)
        path.cubicTo(10, 8, 21, 7, 23, 14)
        path.cubicTo(30, 14, 30, 25, 23, 25)
        path.closeSubpath()
        painter.drawPath(path)
        painter.drawLine(16, 22, 16, 15); painter.drawLine(13, 18, 16, 15); painter.drawLine(16, 15, 19, 18)
    elif name == 'book':
        painter.drawRoundedRect(QRectF(6, 5, 9, 22), 2, 2)
        painter.drawRoundedRect(QRectF(15, 5, 6, 22), 2, 2)
        painter.save()
        painter.translate(23, 7)
        painter.rotate(-12)
        painter.drawRoundedRect(QRectF(0, 0, 5, 20), 1.5, 1.5)
        painter.restore()
    elif name == 'add':
        painter.drawRoundedRect(QRectF(6, 6, 20, 20), 6, 6)
        painter.drawLine(16, 11, 16, 21); painter.drawLine(11, 16, 21, 16)
    elif name == 'download':
        painter.drawLine(16, 5, 16, 20)
        painter.drawLine(10, 14, 16, 20); painter.drawLine(16, 20, 22, 14)
        painter.drawLine(6, 23, 6, 27); painter.drawLine(6, 27, 26, 27); painter.drawLine(26, 27, 26, 23)
    elif name == 'check':
        painter.drawEllipse(QRectF(5, 5, 22, 22))
        painter.drawLine(10, 16, 14, 20); painter.drawLine(14, 20, 22, 12)
    elif name == 'link':
        painter.drawRoundedRect(QRectF(4, 12, 13, 8), 4, 4)
        painter.drawRoundedRect(QRectF(15, 12, 13, 8), 4, 4)
    elif name == 'search':
        painter.drawEllipse(QRectF(6, 6, 15, 15))
        painter.drawLine(19, 19, 26, 26)
    elif name == 'play':
        painter.setBrush(QColor(color))
        painter.drawPolygon(QPolygonF([QPointF(11, 8), QPointF(24, 16), QPointF(11, 24)]))
    elif name == 'folder':
        path = QPainterPath()
        path.moveTo(5, 9); path.lineTo(13, 9); path.lineTo(15, 12); path.lineTo(27, 12)
        path.lineTo(27, 25); path.lineTo(5, 25); path.closeSubpath()
        painter.drawPath(path)
    elif name == 'refresh':
        painter.drawArc(QRectF(7, 7, 18, 18), 30*16, 290*16)
        painter.drawLine(24, 6, 24, 12); painter.drawLine(24, 12, 18, 12)
    else:
        for y, x in ((9, 12), (16, 21), (23, 14)):
            painter.drawLine(5, y, x-3, y); painter.drawLine(x+3, y, 27, y)
            painter.drawEllipse(QRectF(x-3, y-3, 6, 6))
    painter.end()
    return QIcon(pixmap)
