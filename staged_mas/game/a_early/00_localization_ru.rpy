init -900 python:

    _MAS_RU_FONT_KEYS = (
        ("gui/font/Aller_Rg.ttf", False, False, "mod_assets/font/ru_sans.ttf", False, False),
        ("gui/font/Aller_Rg.ttf", True, False, "mod_assets/font/ru_sans_bold.ttf", False, False),
        ("gui/font/Aller_Rg.ttf", False, True, "mod_assets/font/ru_sans_italic.ttf", False, False),
        ("gui/font/Aller_Rg.ttf", True, True, "mod_assets/font/ru_sans_bolditalic.ttf", False, False),
        ("gui/font/RifficFree-Bold.ttf", False, False, "mod_assets/font/ru_display.ttf", False, False),
        ("gui/font/RifficFree-Bold.ttf", True, False, "mod_assets/font/ru_display.ttf", False, False),
        ("gui/font/RifficFree-Bold.ttf", False, True, "mod_assets/font/ru_display.ttf", False, True),
        ("gui/font/RifficFree-Bold.ttf", True, True, "mod_assets/font/ru_display.ttf", False, True),
        ("gui/font/Halogen.ttf", False, False, "mod_assets/font/ru_hand.ttf", False, False),
        ("gui/font/Halogen.ttf", True, False, "mod_assets/font/ru_hand.ttf", True, False),
        ("gui/font/Halogen.ttf", False, True, "mod_assets/font/ru_hand.ttf", False, False),
        ("gui/font/Halogen.ttf", True, True, "mod_assets/font/ru_hand.ttf", True, False),
        ("gui/font/m1.TTF", False, False, "mod_assets/font/ru_hand.ttf", False, False),
        ("gui/font/m1.TTF", True, False, "mod_assets/font/ru_hand.ttf", True, False),
        ("mod_assets/font/m1_fixed.ttf", False, False, "mod_assets/font/ru_hand.ttf", False, False),
        ("mod_assets/font/m1_fixed.ttf", True, False, "mod_assets/font/ru_hand.ttf", True, False),
        ("gui/font/VerilySerifMono.otf", False, False, "mod_assets/font/ru_mono.ttf", False, False),
        ("gui/font/VerilySerifMono.otf", True, False, "mod_assets/font/ru_mono.ttf", True, False),
        ("gui/font/F25_Bank_Printer.ttf", False, False, "mod_assets/font/ru_mono.ttf", False, False),
        ("gui/font/F25_Bank_Printer.ttf", True, False, "mod_assets/font/ru_mono.ttf", True, False),
        ("gui/font/Vera.ttf", False, False, "mod_assets/font/ru_sans.ttf", False, False),
        ("gui/font/Vera.ttf", True, False, "mod_assets/font/ru_sans_bold.ttf", False, False),
        ("gui/font/y1.ttf", False, False, "mod_assets/font/ru_hand.ttf", False, False),
        ("gui/font/y3.ttf", False, False, "mod_assets/font/ru_hand.ttf", False, False),
        ("gui/font/s1.ttf", False, False, "mod_assets/font/ru_hand.ttf", False, False),
    )

    def mas_is_ru():
        try:
            return getattr(_preferences, "language", None) == "russian"
        except Exception:
            return False

    def mas_apply_ru_fonts():
        is_ru = mas_is_ru()
        for src, sb, si, dst, db, di in _MAS_RU_FONT_KEYS:
            key = (src, sb, si)
            if is_ru:
                config.font_replacement_map[key] = (dst, db, di)
            else:
                config.font_replacement_map.pop(key, None)

    def mas_tr(text):
        if text is None:
            return text
        if not getattr(_preferences, "language", None):
            return text
        try:
            res = renpy.translate_string(text)
            if res != text:
                return res
            if isinstance(text, str):
                u = text.decode("utf-8", "ignore")
                res = renpy.translate_string(u)
                return res if res != u else text
            return res
        except Exception:
            return text

    def _mas_to_u(text):
        if text is None:
            return u""
        if isinstance(text, str):
            return text.decode("utf-8", "ignore")
        return unicode(text)

    def mas_tr_lower(text):
        return _mas_to_u(mas_tr(text)).lower()

    def mas_cats_search_str(categories):
        if not categories:
            return u""
        parts = []
        for cat in categories:
            parts.append(_mas_to_u(cat))
            parts.append(_mas_to_u(mas_tr(cat)))
        return u" ".join(parts).lower()

    def mas_dyn_text(text, **kwargs):
        def _render_dyn(st, at):
            return Text(mas_tr(text), **kwargs), 0.5
        return DynamicDisplayable(_render_dyn)

    def mas_tr_cal(tag_prefix, text):
        full = tag_prefix + text
        tr = mas_tr(full)
        if tr.startswith(tag_prefix):
            return tr[len(tag_prefix):]
        return tr

    def _mas_sync_pronouns():
        try:
            if hasattr(store, "mas_set_pronouns"):
                store.mas_set_pronouns()
        except Exception:
            pass

    def mas_ru_switch_language(lang):
        renpy.change_language(lang)
        persistent._mas_ru_default_applied = True
        mas_apply_ru_fonts()
        _mas_sync_pronouns()
        try:
            if hasattr(store, "masl_apply_font_sizes"):
                store.masl_apply_font_sizes(rebuild=False)
        except Exception:
            pass
        style.rebuild()
        renpy.restart_interaction()

    if mas_apply_ru_fonts not in config.change_language_callbacks:
        config.change_language_callbacks.append(mas_apply_ru_fonts)

init 1200 python:
    if not getattr(persistent, "_mas_ru_default_applied", False):
        persistent._mas_ru_default_applied = True
        _preferences.language = "russian"
    mas_apply_ru_fonts()
    _mas_sync_pronouns()
