# Android 17 / API 21-37 unified native bridge and screen helpers for Monika After Story

init -50 python:
    def _mas_android_to_bytes(val):
        if val is None:
            return ""
        if isinstance(val, unicode):
            return val.encode("utf-8")
        return str(val)

    def _mas_android_autoclass(cls_name):
        from jnius import autoclass
        return autoclass(str(cls_name))

init 50 python:
    import os
    import time
    import datetime

    if renpy.android:
        def mas_android_open_toolbox(tab=None):
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                if tab:
                    MasBridge.openToolsTab(_mas_android_to_bytes(tab))
                else:
                    MasBridge.openToolboxActivity()
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Failed to open toolbox: {}".format(e))

        def mas_android_open_dashboard():
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                MasBridge.openToolsDashboard()
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Failed to open dashboard: {}".format(e))

        def mas_android_enter_pip():
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                MasBridge.enterPictureInPicture()
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Failed to enter PiP: {}".format(e))

        def mas_android_share_monika():
            try:
                PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                return bool(MasBridge.shareMonikaCharacterFile(PythonSDLActivity.mActivity))
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Failed to share monika file: {}".format(e))
                return False

        def mas_android_create_gift(filename, content=""):
            try:
                PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                return bool(
                    MasBridge.createGiftOrNote(
                        PythonSDLActivity.mActivity,
                        _mas_android_to_bytes(filename),
                        _mas_android_to_bytes(content)
                    )
                )
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Gift creation error: {}".format(e))
                return False

        def mas_android_reload_custom_bgm():
            try:
                if hasattr(store, "songs") and hasattr(store.songs, "initMusicChoices"):
                    sayori_mode = (
                        hasattr(store, "mas_egg_manager")
                        and store.mas_egg_manager.sayori_enabled()
                    )
                    store.songs.initMusicChoices(sayori_mode)
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                MasBridge.showToastMessage(_mas_android_to_bytes(_("Custom music list reloaded!")))
            except Exception as e:
                mas_utils.mas_log.error("[Android Bridge] Music reload failed: {}".format(e))

        # --- Real Android App Watcher & Window Reaction overrides ---
        def _mas_android_get_active_window():
            try:
                PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
                AndroidAppWatcher = _mas_android_autoclass("org.renpy.android.AndroidAppWatcher")
                active_title = AndroidAppWatcher.getActiveWindowTitle(PythonSDLActivity.mActivity)
                if active_title is None:
                    return ""
                if isinstance(active_title, str):
                    return active_title.decode("utf-8", "ignore")
                return active_title
            except Exception as e:
                mas_utils.mas_log.error("[Android Window Watcher] Error: {}".format(e))
                return ""

        def _mas_android_get_window_pos():
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                bounds = MasBridge.getWindowBounds()
                return (int(bounds[0]), int(bounds[1]), int(bounds[2]), int(bounds[3]))
            except Exception:
                return (0, 0, 1280, 720)

        def _mas_android_get_mouse_pos():
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                if not MasBridge.isMasWindowFocused():
                    return (-1000, -1000)
                coords = MasBridge.getLastTouchCoords()
                bounds = MasBridge.getWindowBounds()
                w = max(1, int(bounds[2]) - int(bounds[0]))
                h = max(1, int(bounds[3]) - int(bounds[1]))
                sx = int(bounds[0]) + int((float(coords[0]) / 1280.0) * w)
                sy = int(bounds[1]) + int((float(coords[1]) / 720.0) * h)
                return (sx, sy)
            except Exception:
                return (640, 360)

        def _mas_android_is_cursor_in_window():
            try:
                MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
                return bool(MasBridge.isMasWindowFocused())
            except Exception:
                return True

        def _mas_android_show_notif(title, body):
            try:
                NotificationWorker = _mas_android_autoclass("org.renpy.android.NotificationWorker")
                NotificationWorker.showDesktopNotification(
                    _mas_android_to_bytes(title),
                    _mas_android_to_bytes(body)
                )
                return True
            except Exception as e:
                mas_utils.mas_log.error("[Android Notification] Error: {}".format(e))
                return False

        if hasattr(store, "mas_windowutils"):
            store.mas_windowutils._window_get = _mas_android_get_active_window
            store.mas_windowutils._tryShowNotif = _mas_android_show_notif
            store.mas_windowutils.getMASWindowPos = _mas_android_get_window_pos
            store.mas_windowutils.getMousePos = _mas_android_get_mouse_pos
            store.mas_windowutils.isCursorInMASWindow = _mas_android_is_cursor_in_window

        if hasattr(store, "mas_windowreacts"):
            store.mas_windowreacts.can_show_notifs = True
            store.mas_windowreacts.can_do_windowreacts = True

        # --- Real Android Process & Installed App Query Overrides ---
        def _mas_android_get_procs():
            try:
                PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
                AndroidAppWatcher = _mas_android_autoclass("org.renpy.android.AndroidAppWatcher")
                raw = AndroidAppWatcher.getRunningProcessSummary(PythonSDLActivity.mActivity)
                if not raw:
                    return ["monika after story", "python2.7"]
                if isinstance(raw, str):
                    raw = raw.decode("utf-8", "ignore")
                return [line.strip().lower() for line in raw.splitlines() if line.strip()]
            except Exception:
                return ["monika after story", "python2.7"]

        def _mas_android_is_running(proc_list):
            if not proc_list:
                return False
            procs = _mas_android_get_procs()
            for target in proc_list:
                t_low = unicode(target).lower()
                for line in procs:
                    if t_low in line:
                        return True
            return False

        def _mas_android_enumerate_steam():
            try:
                PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
                AndroidAppWatcher = _mas_android_autoclass("org.renpy.android.AndroidAppWatcher")
                raw = AndroidAppWatcher.getInstalledAppNames(PythonSDLActivity.mActivity)
                if not raw:
                    return []
                if isinstance(raw, str):
                    raw = raw.decode("utf-8", "ignore")
                found = []
                for line in raw.splitlines():
                    if "|" in line:
                        pkg, label = line.split("|", 1)
                        if "steam" in pkg.lower() or "game" in pkg.lower() or "ddlc" in label.lower():
                            found.append(label or pkg)
                return found
            except Exception:
                return []

        store.get_procs = _mas_android_get_procs
        store.is_running = _mas_android_is_running
        store.enumerate_steam = _mas_android_enumerate_steam

        # --- Ensure Chess Platform Support ---
        if hasattr(store, "mas_games"):
            def _mas_android_chess_supported():
                return True
            store.mas_games.is_platform_good_for_chess = _mas_android_chess_supported

        # --- Clean OS Pause & Throttled Session Autosave ---
        try:
            PythonSDLActivity = _mas_android_autoclass("org.renpy.android.PythonSDLActivity")
            MasBridge = _mas_android_autoclass("org.renpy.android.MasBridge")
            store._mas_android_was_clean_pause = bool(
                MasBridge.consumeCleanPauseMarker(PythonSDLActivity.mActivity)
            )
        except Exception:
            store._mas_android_was_clean_pause = False

        _mas_android_last_autosave = time.time()

        def _mas_android_interact_autosave():
            global _mas_android_last_autosave
            now = time.time()
            if (now - _mas_android_last_autosave) >= 20.0:
                _mas_android_last_autosave = now
                try:
                    persistent._mas_android_last_active_dt = datetime.datetime.now()
                    renpy.save_persistent()
                except Exception:
                    pass

        if _mas_android_interact_autosave not in config.interact_callbacks:
            config.interact_callbacks.append(_mas_android_interact_autosave)


# Touch-friendly On-Screen Keyboard for Hangman (A-Z, ?, !, and Keyboard fallback)
screen mas_hangman_touchpad(avail_letters, instruct_txt="Guess a letter"):
    zorder 60
    $ _hm_use_ru = any(ord(c) >= 1024 for c in avail_letters) or (mas_is_ru() and not any(c in "abcdefghijklmnopqrstuvwxyz" for c in avail_letters))
    $ _hm_rows = (u"йцукенгшщзхъ", u"фывапролджэ", u"ячсмитьбюё") if _hm_use_ru else ("qwertyuiop", "asdfghjkl", "zxcvbnm")
    $ _hm_ksize = 42 if _hm_use_ru else 52
    frame:
        xalign 0.5
        yalign 0.96
        xpadding 14
        ypadding 12
        background "#1E1622DD"

        vbox:
            spacing 8
            xalign 0.5

            text "[mas_tr(instruct_txt)]":
                size 18
                color "#FFFFFF"
                xalign 0.5

            for row_letters in _hm_rows:
                hbox:
                    spacing 5
                    xalign 0.5
                    for ch in row_letters:
                        $ ch_enabled = ch in avail_letters
                        textbutton ch.upper():
                            xsize _hm_ksize
                            ysize 44
                            sensitive ch_enabled
                            action Return(ch)

            hbox:
                spacing 14
                xalign 0.5
                textbutton _("Hint (?)"):
                    ysize 44
                    action Return("?")
                textbutton _("Give Up (!)"):
                    ysize 44
                    action Return("!")
                textbutton _("Android Tools"):
                    ysize 44
                    action Function(mas_android_open_toolbox)
