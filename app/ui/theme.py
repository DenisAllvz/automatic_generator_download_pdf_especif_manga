"""Ink-and-paper look: near-black shelves (dark) or warm paper (light) with one vermilion accent."""

PALETTES = {
    True: dict(bg='#0e0f13', surface='#16171d', raised='#1d1f27', field='#121318', text='#eceaf0',
               muted='#8e8c99', faint='#5d5b68', border='#262833', hover='#23252f', accent='#ff6b4a',
               accent_hover='#ff8466', accent_soft='#3a1f1a', on_accent='#160a07',
               success='#3ccf91', warning='#f0b44c', danger='#ff6b7a'),
    False: dict(bg='#f5f2ec', surface='#fffdf9', raised='#efebe3', field='#ffffff', text='#1c1a17',
                muted='#6f6a61', faint='#a39d92', border='#e3ddd2', hover='#ebe6dc', accent='#e2492b',
                accent_hover='#c93c20', accent_soft='#fbe3dc', on_accent='#ffffff',
                success='#16955f', warning='#b77a12', danger='#d23b4c'),
}


def colors(dark):
    return PALETTES[bool(dark)]


def asset(name):
    import sys
    from pathlib import Path
    root = Path(getattr(sys, '_MEIPASS', Path(__file__).resolve().parents[2]))
    return (root / 'assets' / name).as_posix()


def stylesheet(dark):
    c = colors(dark)
    check = asset('check.svg')
    return f'''
        QWidget {{ color: {c['text']}; font-family: 'Segoe UI Variable Text', 'Segoe UI'; font-size: 13px; }}
        QMainWindow, QWidget#main, QWidget#page, QWidget#pageBody {{ background: {c['bg']}; }}
        QDialog {{ background: {c['bg']}; }}
        QToolTip {{ background: {c['raised']}; color: {c['text']}; border: 1px solid {c['border']}; padding: 6px; }}

        QWidget#sidebar {{ background: {c['surface']}; border-right: 1px solid {c['border']}; }}
        QLabel#brand {{ font-size: 17px; font-weight: 700; padding: 4px 6px 0 6px; }}
        QLabel#brandMark {{ background: {c['accent']}; color: {c['on_accent']}; border-radius: 8px; font-weight: 800; font-size: 15px; }}
        QLabel#brandSub {{ color: {c['muted']}; font-size: 11px; padding: 0 6px; }}
        QPushButton#nav {{ background: transparent; border: none; border-radius: 8px; padding: 10px 12px; text-align: left;
                           color: {c['muted']}; font-weight: 600; font-size: 13px; }}
        QPushButton#nav:hover {{ background: {c['hover']}; color: {c['text']}; }}
        QPushButton#nav:checked {{ background: {c['accent_soft']}; color: {c['accent']}; }}
        QLabel#navBadge {{ background: {c['accent']}; color: {c['on_accent']}; border-radius: 9px; font-size: 11px; font-weight: 700; padding: 0 6px; }}
        QFrame#activity {{ background: {c['raised']}; border: 1px solid {c['border']}; border-radius: 10px; }}
        QLabel#activityTitle {{ font-size: 12px; font-weight: 600; }}
        QLabel#activityText {{ color: {c['muted']}; font-size: 11px; }}

        QFrame#topbar {{ background: {c['bg']}; border-bottom: 1px solid {c['border']}; }}
        QLineEdit#linkInput {{ font-size: 14px; padding: 11px 14px; border-radius: 10px; }}

        QLabel {{ background: transparent; border: none; }}
        QLabel#heading {{ font-size: 26px; font-weight: 700; }}
        QLabel#subheading {{ font-size: 20px; font-weight: 700; }}
        QLabel#sectionTitle {{ font-size: 15px; font-weight: 700; }}
        QLabel#caption, QLabel#statLabel {{ color: {c['muted']}; }}
        QLabel#faint {{ color: {c['faint']}; font-size: 12px; }}
        QLabel#accentText {{ color: {c['accent']}; font-weight: 600; }}
        QLabel#successText {{ color: {c['success']}; font-weight: 600; }}
        QLabel#warningText {{ color: {c['warning']}; font-weight: 600; }}
        QLabel#dangerText {{ color: {c['danger']}; font-weight: 600; }}
        QLabel#pill {{ background: {c['raised']}; border: 1px solid {c['border']}; border-radius: 11px; padding: 3px 10px; color: {c['muted']}; font-size: 12px; }}
        QLabel#cover {{ background: {c['raised']}; border-radius: 10px; color: {c['faint']}; }}
        QLabel#emptyTitle {{ font-size: 18px; font-weight: 700; }}

        QFrame#card {{ background: {c['surface']}; border: 1px solid {c['border']}; border-radius: 14px; }}
        QFrame#stepCard {{ background: {c['surface']}; border: 1px solid {c['border']}; border-radius: 12px; }}
        QFrame#stepDone {{ background: {c['surface']}; border: 1px solid {c['success']}; border-radius: 12px; }}
        QFrame#banner {{ background: {c['accent_soft']}; border: 1px solid {c['accent']}; border-radius: 12px; }}
        QFrame#divider {{ background: {c['border']}; max-height: 1px; min-height: 1px; border: none; }}
        QFrame#continueCard {{ background: {c['surface']}; border: 1px solid {c['border']}; border-radius: 12px; }}
        QFrame#continueCard:hover {{ border-color: {c['accent']}; }}

        QPushButton {{ background: {c['raised']}; border: 1px solid {c['border']}; border-radius: 9px; padding: 9px 16px; font-weight: 600; }}
        QPushButton:hover {{ background: {c['hover']}; border-color: {c['faint']}; }}
        QPushButton:pressed {{ background: {c['border']}; }}
        QPushButton#primary {{ background: {c['accent']}; border-color: {c['accent']}; color: {c['on_accent']}; }}
        QPushButton#primary:hover {{ background: {c['accent_hover']}; border-color: {c['accent_hover']}; }}
        QPushButton#primary:disabled {{ background: {c['raised']}; border-color: {c['border']}; color: {c['faint']}; }}
        QPushButton#ghost, QPushButton#link {{ background: transparent; border: none; color: {c['muted']}; padding: 8px 10px; }}
        QPushButton#ghost:hover, QPushButton#link:hover {{ color: {c['text']}; background: {c['hover']}; }}
        QPushButton#link {{ color: {c['accent']}; }}
        QPushButton#danger {{ background: transparent; border: 1px solid {c['border']}; color: {c['danger']}; }}
        QPushButton#danger:hover {{ border-color: {c['danger']}; }}
        QPushButton:disabled {{ color: {c['faint']}; background: {c['raised']}; border-color: {c['border']}; }}
        QPushButton#ghost:disabled, QPushButton#link:disabled {{ background: transparent; }}

        QLineEdit, QSpinBox, QComboBox {{ background: {c['field']}; border: 1px solid {c['border']}; border-radius: 9px; padding: 8px 10px;
                                          selection-background-color: {c['accent']}; selection-color: {c['on_accent']}; }}
        QLineEdit:focus, QComboBox:focus, QSpinBox:focus {{ border-color: {c['accent']}; }}
        QSpinBox::up-button, QSpinBox::down-button {{ width: 0; border: none; }}
        QComboBox::drop-down {{ border: none; width: 22px; }}
        QComboBox QAbstractItemView {{ background: {c['surface']}; border: 1px solid {c['border']}; selection-background-color: {c['hover']}; outline: none; }}
        QTextEdit {{ background: {c['field']}; border: 1px solid {c['border']}; border-radius: 10px; padding: 6px; }}

        QListWidget, QTableWidget {{ background: {c['surface']}; border: 1px solid {c['border']}; border-radius: 12px; outline: none;
                                     selection-background-color: {c['hover']}; selection-color: {c['text']}; }}
        QListWidget#coverGrid {{ background: transparent; border: none; }}
        QListWidget#coverGrid::item {{ border: none; border-radius: 10px; padding: 4px; margin: 4px; color: {c['text']}; }}
        QListWidget#coverGrid::item:hover {{ background: {c['hover']}; }}
        QListWidget#coverGrid::item:selected {{ background: {c['hover']}; }}
        QListWidget::item {{ padding: 9px 10px; border-bottom: 1px solid {c['border']}; }}
        QListWidget::item:hover {{ background: {c['hover']}; }}
        QListWidget::indicator, QCheckBox::indicator {{ width: 16px; height: 16px; border-radius: 4px; border: 1px solid {c['faint']}; background: {c['field']}; }}
        QListWidget::indicator:checked, QCheckBox::indicator:checked {{ background: {c['accent']}; border-color: {c['accent']}; image: url({check}); }}
        QTableWidget::item {{ padding: 8px 10px; border-bottom: 1px solid {c['border']}; }}
        QTableWidget::item:selected {{ background: {c['hover']}; color: {c['text']}; }}
        QHeaderView::section {{ background: {c['surface']}; padding: 10px; border: none; border-bottom: 1px solid {c['border']};
                                color: {c['muted']}; font-size: 11px; font-weight: 700; text-transform: uppercase; }}
        QTableCornerButton::section {{ background: {c['surface']}; border: none; }}

        QProgressBar {{ background: {c['raised']}; border: none; border-radius: 4px; text-align: center; min-height: 8px; max-height: 8px; color: transparent; }}
        QProgressBar::chunk {{ background: {c['accent']}; border-radius: 4px; }}
        QProgressBar#thin {{ min-height: 4px; max-height: 4px; border-radius: 2px; }}
        QProgressBar#thin::chunk {{ border-radius: 2px; }}

        QScrollArea {{ border: none; background: transparent; }}
        QScrollArea > QWidget > QWidget {{ background: transparent; }}
        QScrollBar:vertical {{ background: transparent; width: 10px; margin: 2px; }}
        QScrollBar::handle:vertical {{ background: {c['border']}; border-radius: 4px; min-height: 40px; }}
        QScrollBar::handle:vertical:hover {{ background: {c['faint']}; }}
        QScrollBar:horizontal {{ background: transparent; height: 10px; margin: 2px; }}
        QScrollBar::handle:horizontal {{ background: {c['border']}; border-radius: 4px; min-width: 40px; }}
        QScrollBar::add-line, QScrollBar::sub-line {{ height: 0; width: 0; }}
        QScrollBar::add-page, QScrollBar::sub-page {{ background: transparent; }}

        QMenu {{ background: {c['surface']}; border: 1px solid {c['border']}; border-radius: 10px; padding: 6px; }}
        QMenu::item {{ padding: 8px 22px; border-radius: 6px; }}
        QMenu::item:selected {{ background: {c['hover']}; }}
        QCheckBox {{ spacing: 8px; }}
        QStatusBar {{ background: {c['bg']}; color: {c['muted']}; font-size: 11px; border-top: 1px solid {c['border']}; }}
        QMessageBox {{ background: {c['surface']}; }}
    '''
