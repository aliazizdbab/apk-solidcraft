(function () {
    if (window.__apkSolidcraftBridgeLoaded) return;
    window.__apkSolidcraftBridgeLoaded = true;

    // =========================================================================
    // 1) Sticky Modifiers + Temporary Nav Shift
    //    Patched on prototypes so eframe, egui, and SolidCraft pointer_stream
    //    all observe held modifiers consistently.
    // =========================================================================
    const modState = { ctrl: false, alt: false, shift: false };
    let navForceShift = false;
    let touchMode = 'select'; // 'select' | 'orbit' | 'pan' | 'right'
    let palmRejectionEnabled = true;

    function patchModifierGetter(proto, prop, stateKey) {
        if (!proto) return;
        const desc = Object.getOwnPropertyDescriptor(proto, prop);
        if (!desc || !desc.get) return;
        const origGet = desc.get;
        Object.defineProperty(proto, prop, {
            configurable: true,
            enumerable: desc.enumerable,
            get: function () {
                if (stateKey === 'shift' && (this.__apkForceShift || navForceShift)) return true;
                return Boolean(modState[stateKey] || origGet.call(this));
            }
        });
    }

    // MouseEvent covers PointerEvent and WheelEvent as well
    patchModifierGetter(MouseEvent.prototype, 'ctrlKey', 'ctrl');
    patchModifierGetter(MouseEvent.prototype, 'altKey', 'alt');
    patchModifierGetter(MouseEvent.prototype, 'shiftKey', 'shift');
    patchModifierGetter(KeyboardEvent.prototype, 'ctrlKey', 'ctrl');
    patchModifierGetter(KeyboardEvent.prototype, 'altKey', 'alt');
    patchModifierGetter(KeyboardEvent.prototype, 'shiftKey', 'shift');
    if (typeof TouchEvent !== 'undefined') {
        patchModifierGetter(TouchEvent.prototype, 'ctrlKey', 'ctrl');
        patchModifierGetter(TouchEvent.prototype, 'altKey', 'alt');
        patchModifierGetter(TouchEvent.prototype, 'shiftKey', 'shift');
    }

    // =========================================================================
    // 2) Keyboard & Dimension Input Injection (never touches the canvas)
    // =========================================================================
    function getKeyTarget() {
        const active = document.activeElement;
        if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) {
            return active;
        }
        return document.getElementById('solidcraft_canvas') || document.querySelector('canvas') || window;
    }

    function dispatchKeyEvent(type, key, code, keyCode, ctrl, alt, shift, explicitTarget) {
        const target = explicitTarget || getKeyTarget();
        const ev = new KeyboardEvent(type, {
            key: key,
            code: code,
            keyCode: keyCode,
            which: keyCode,
            ctrlKey: Boolean(ctrl || modState.ctrl),
            altKey: Boolean(alt || modState.alt),
            shiftKey: Boolean(shift || modState.shift || navForceShift),
            bubbles: true,
            cancelable: true,
            composed: true
        });
        target.dispatchEvent(ev);
    }

    function charToKeyInfo(ch) {
        if (ch >= '0' && ch <= '9') {
            return { key: ch, code: 'Digit' + ch, keyCode: ch.charCodeAt(0), shift: false };
        }
        if (ch >= 'a' && ch <= 'z') {
            return { key: ch, code: 'Key' + ch.toUpperCase(), keyCode: ch.toUpperCase().charCodeAt(0), shift: false };
        }
        if (ch >= 'A' && ch <= 'Z') {
            return { key: ch, code: 'Key' + ch, keyCode: ch.charCodeAt(0), shift: true };
        }
        const map = {
            '.': { key: '.', code: 'Period', keyCode: 190, shift: false },
            ',': { key: ',', code: 'Comma', keyCode: 188, shift: false },
            '-': { key: '-', code: 'Minus', keyCode: 189, shift: false },
            '+': { key: '+', code: 'Equal', keyCode: 187, shift: true },
            '=': { key: '=', code: 'Equal', keyCode: 187, shift: false },
            '*': { key: '*', code: 'Digit8', keyCode: 56, shift: true },
            '/': { key: '/', code: 'Slash', keyCode: 191, shift: false },
            '(': { key: '(', code: 'Digit9', keyCode: 57, shift: true },
            ')': { key: ')', code: 'Digit0', keyCode: 48, shift: true },
            ' ': { key: ' ', code: 'Space', keyCode: 32, shift: false },
            '_': { key: '_', code: 'Minus', keyCode: 189, shift: true }
        };
        return map[ch] || { key: ch, code: '', keyCode: ch.charCodeAt(0), shift: false };
    }

    window.__apkSetModifier = function (name, active) {
        const next = Boolean(active);
        if (modState[name] === next) return;
        const keyMap = {
            ctrl: { key: 'Control', code: 'ControlLeft', keyCode: 17 },
            alt: { key: 'Alt', code: 'AltLeft', keyCode: 18 },
            shift: { key: 'Shift', code: 'ShiftLeft', keyCode: 16 }
        };
        const info = keyMap[name];
        if (!info) return;
        modState[name] = next;
        dispatchKeyEvent(
            next ? 'keydown' : 'keyup',
            info.key,
            info.code,
            info.keyCode,
            name === 'ctrl' && next,
            name === 'alt' && next,
            name === 'shift' && next
        );
    };

    window.__apkDispatchKey = function (key, code, keyCode, ctrl, alt, shift) {
        dispatchKeyEvent('keydown', key, code, keyCode, !!ctrl, !!alt, !!shift);
        dispatchKeyEvent('keyup', key, code, keyCode, !!ctrl, !!alt, !!shift);
    };

    function sendSingleChar(ch) {
        const active = document.activeElement;
        const isInput = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA');
        if (isInput) {
            active.value = (active.value || '') + ch;
            active.dispatchEvent(new InputEvent('input', {
                data: ch,
                inputType: 'insertText',
                bubbles: true,
                cancelable: false
            }));
        } else {
            const info = charToKeyInfo(ch);
            dispatchKeyEvent('keydown', info.key, info.code, info.keyCode, false, false, info.shift);
            dispatchKeyEvent('keyup', info.key, info.code, info.keyCode, false, false, info.shift);
        }
    }

    window.__apkTypeText = function (text) {
        if (!text) return;
        const chars = Array.from(String(text));
        if (chars.length === 1) {
            sendSingleChar(chars[0]);
            return;
        }
        const active = document.activeElement;
        const isInput = active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA');
        if (isInput) {
            active.value = (active.value || '') + text;
            active.dispatchEvent(new InputEvent('input', {
                data: text,
                inputType: 'insertText',
                bubbles: true,
                cancelable: false
            }));
            return;
        }
        let i = 0;
        const step = function () {
            if (i >= chars.length) return;
            sendSingleChar(chars[i++]);
            if (i < chars.length) setTimeout(step, 18);
        };
        step();
    };

    window.__apkSetTouchMode = function (mode) {
        touchMode = mode || 'select';
    };

    window.__apkSetPalmRejection = function (enabled) {
        palmRejectionEnabled = Boolean(enabled);
    };

    let penBarrelFromAndroid = false;
    window.__apkSetPenBarrel = function (held) {
        penBarrelFromAndroid = Boolean(held);
    };

    window.__apkSyncState = function (ctrl, shift, alt, mode, palmReject) {
        modState.ctrl = Boolean(ctrl);
        modState.shift = Boolean(shift);
        modState.alt = Boolean(alt);
        touchMode = mode || 'select';
        if (typeof palmReject === 'boolean') palmRejectionEnabled = palmReject;
    };

    // =========================================================================
    // 3) Unified Dual Event Dispatcher
    //    eframe 0.37 web reads MouseEvents (mousedown/mousemove/mouseup),
    //    while SolidCraft's pointer_stream.rs & mouse_buttons.rs read PointerEvents.
    // =========================================================================
    let lastSyntheticMouseMs = 0;

    function getCanvas(target) {
        if (target && (target.id === 'solidcraft_canvas' || target.tagName === 'CANVAS')) {
            return target;
        }
        return document.getElementById('solidcraft_canvas') || document.querySelector('canvas');
    }

    function isCanvasTarget(target) {
        return target && (target.id === 'solidcraft_canvas' || target.tagName === 'CANVAS');
    }

    function dispatchMouse(canvas, type, coords, button, buttons, forceShift) {
        if (!canvas) return;
        lastSyntheticMouseMs = performance.now();
        const ev = new MouseEvent(type, {
            button: button,
            buttons: buttons,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            ctrlKey: modState.ctrl,
            altKey: modState.alt,
            shiftKey: Boolean(forceShift || navForceShift || modState.shift),
            view: window,
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ev.__apkSynthetic = true;
        if (forceShift) ev.__apkForceShift = true;
        canvas.dispatchEvent(ev);
    }

    function dispatchPointer(canvas, type, coords, button, buttons, forceShift, pointerType) {
        if (!canvas) return;
        const ev = new PointerEvent(type, {
            pointerId: 1,
            pointerType: pointerType || 'mouse',
            isPrimary: true,
            button: button,
            buttons: buttons,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            ctrlKey: modState.ctrl,
            altKey: modState.alt,
            shiftKey: Boolean(forceShift || navForceShift || modState.shift),
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ev.__apkSynthetic = true;
        if (forceShift) ev.__apkForceShift = true;
        canvas.dispatchEvent(ev);
    }

    function dispatchContextMenu(canvas, coords) {
        if (!canvas) return;
        const ctxEv = new MouseEvent('contextmenu', {
            button: 2,
            buttons: 0,
            clientX: coords.clientX,
            clientY: coords.clientY,
            screenX: coords.screenX || coords.clientX,
            screenY: coords.screenY || coords.clientY,
            view: window,
            bubbles: true,
            cancelable: true,
            composed: true
        });
        ctxEv.__apkSynthetic = true;
        canvas.dispatchEvent(ctxEv);
    }

    function beginOrbitDrag(canvas, coords) {
        navForceShift = true;
        if (!modState.shift) {
            dispatchKeyEvent('keydown', 'Shift', 'ShiftLeft', 16, false, false, true, window);
        }
        dispatchPointer(canvas, 'pointermove', coords, -1, 0, true, 'mouse');
        dispatchMouse(canvas, 'mousemove', coords, 0, 0, true);
        dispatchPointer(canvas, 'pointerdown', coords, 1, 4, true, 'mouse');
        dispatchMouse(canvas, 'mousedown', coords, 1, 4, true);
    }

    function moveOrbitDrag(canvas, coords) {
        dispatchPointer(canvas, 'pointermove', coords, -1, 4, true, 'mouse');
        dispatchMouse(canvas, 'mousemove', coords, 0, 4, true);
    }

    function endOrbitDrag(canvas, coords) {
        dispatchPointer(canvas, 'pointerup', coords, 1, 0, true, 'mouse');
        dispatchMouse(canvas, 'mouseup', coords, 1, 0, true);
        navForceShift = false;
        if (!modState.shift) {
            dispatchKeyEvent('keyup', 'Shift', 'ShiftLeft', 16, false, false, false, window);
        }
    }

    function beginPanDrag(canvas, coords) {
        // Fusion default preset: bare Middle Drag (NO Shift) = Pan
        dispatchPointer(canvas, 'pointermove', coords, -1, 0, false, 'mouse');
        dispatchMouse(canvas, 'mousemove', coords, 0, 0, false);
        dispatchPointer(canvas, 'pointerdown', coords, 1, 4, false, 'mouse');
        dispatchMouse(canvas, 'mousedown', coords, 1, 4, false);
    }

    function movePanDrag(canvas, coords) {
        dispatchPointer(canvas, 'pointermove', coords, -1, 4, false, 'mouse');
        dispatchMouse(canvas, 'mousemove', coords, 0, 4, false);
    }

    function endPanDrag(canvas, coords) {
        dispatchPointer(canvas, 'pointerup', coords, 1, 0, false, 'mouse');
        dispatchMouse(canvas, 'mouseup', coords, 1, 0, false);
    }

    // Suppress Chromium's delayed compatibility MouseEvents after our synthetic ones
    for (const mouseType of ['mousedown', 'mousemove', 'mouseup']) {
        window.addEventListener(mouseType, function (e) {
            if (e.__apkSynthetic) return;
            if (!isCanvasTarget(e.target)) return;
            if (performance.now() - lastSyntheticMouseMs < 450) {
                e.preventDefault();
                e.stopImmediatePropagation();
            }
        }, true);
    }

    // =========================================================================
    // 4) S Pen (Galaxy S23 Ultra) + 1-Finger Touch Modes + 2-Finger Pinch-Zoom
    // =========================================================================
    let activeTouchPointerId = null;
    let activeTouchModeAtStart = null;
    let activeTouchCoords = { clientX: 0, clientY: 0, screenX: 0, screenY: 0 };
    let activeTouchCount = 0;
    let multiTouchActive = false;

    let lastPenTimeMs = -10000;
    let penDown = false;
    let penBarrelSession = null; // { startX, startY, orbiting, canvas }

    function cancelActiveTouchDrag(coords) {
        if (activeTouchPointerId === null) return;
        const canvas = getCanvas(null);
        const mode = activeTouchModeAtStart;
        const c = coords || activeTouchCoords;
        activeTouchPointerId = null;
        activeTouchModeAtStart = null;
        if (!canvas) return;
        if (mode === 'orbit') {
            endOrbitDrag(canvas, c);
        } else if (mode === 'pan') {
            endPanDrag(canvas, c);
        } else if (mode === 'select') {
            dispatchPointer(canvas, 'pointerup', c, 0, 0, false, 'mouse');
            dispatchMouse(canvas, 'mouseup', c, 0, 0, false);
        } else if (mode === 'right') {
            dispatchPointer(canvas, 'pointerup', c, 2, 0, false, 'mouse');
            dispatchMouse(canvas, 'mouseup', c, 2, 0, false);
        }
    }

    // Touch events: block duplicate S Pen TouchEvents and 1-finger touches handled synthetically,
    // while keeping 2-finger pinch/zoom and pan completely native for SolidCraft.
    window.addEventListener('touchstart', function (e) {
        activeTouchCount = e.touches.length;
        if (!isCanvasTarget(e.target)) return;

        // S Pen fires duplicate TouchEvents on Android Chromium without Safari's touchType="stylus"
        if (penDown || (performance.now() - lastPenTimeMs < 80 && e.touches.length === 1)) {
            e.preventDefault();
            e.stopImmediatePropagation();
            return;
        }

        if (e.touches.length >= 2) {
            multiTouchActive = true;
            cancelActiveTouchDrag(null);
            return;
        }

        if (!multiTouchActive && e.touches.length === 1) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }, { capture: true, passive: false });

    window.addEventListener('touchmove', function (e) {
        activeTouchCount = e.touches.length;
        if (!isCanvasTarget(e.target)) return;

        if (penDown || (performance.now() - lastPenTimeMs < 80 && e.touches.length === 1)) {
            e.preventDefault();
            e.stopImmediatePropagation();
            return;
        }

        if (multiTouchActive || e.touches.length >= 2) {
            return;
        }

        e.preventDefault();
        e.stopImmediatePropagation();
    }, { capture: true, passive: false });

    function onTouchEndOrCancel(e) {
        activeTouchCount = e.touches.length;
        if (e.touches.length === 0) {
            const wasMulti = multiTouchActive;
            multiTouchActive = false;
            if (isCanvasTarget(e.target) && !wasMulti && (penDown || activeTouchPointerId !== null)) {
                e.preventDefault();
                e.stopImmediatePropagation();
            }
            return;
        }
        if (isCanvasTarget(e.target) && penDown) {
            e.preventDefault();
            e.stopImmediatePropagation();
        }
    }

    window.addEventListener('touchend', onTouchEndOrCancel, { capture: true, passive: false });
    window.addEventListener('touchcancel', onTouchEndOrCancel, { capture: true, passive: false });

    // PointerDown: handle S Pen + 1-finger touch modes
    window.addEventListener('pointerdown', function (e) {
        if (e.__apkSynthetic || !isCanvasTarget(e.target)) return;
        const canvas = e.target;

        // ---- S Pen (Galaxy S23 Ultra) ----
        if (e.pointerType === 'pen') {
            lastPenTimeMs = performance.now();
            penDown = true;
            cancelActiveTouchDrag(null);

            const isBarrel = penBarrelFromAndroid ||
                (e.buttons & 2) !== 0 ||
                (e.buttons & 32) !== 0 ||
                e.button === 2 ||
                e.button === 5;

            if (isBarrel) {
                e.preventDefault();
                e.stopImmediatePropagation();
                penBarrelSession = {
                    startX: e.clientX,
                    startY: e.clientY,
                    screenX: e.screenX,
                    screenY: e.screenY,
                    orbiting: false,
                    canvas: canvas
                };
                return;
            }

            // Normal S Pen tip: let native PointerEvent (pressure/tilt) pass to pointer_stream.rs,
            // and mirror MouseEvent so eframe moves cursor & presses primary button immediately.
            dispatchMouse(canvas, 'mousemove', e, 0, 0, false);
            dispatchMouse(canvas, 'mousedown', e, 0, 1, false);
            return;
        }

        // ---- Finger / Palm Touch ----
        if (e.pointerType !== 'touch') return;

        // JS-layer Palm Rejection
        if (palmRejectionEnabled && (penDown || (activeTouchCount <= 1 && performance.now() - lastPenTimeMs < 450))) {
            e.preventDefault();
            e.stopImmediatePropagation();
            return;
        }

        // Multi-touch pinch/zoom passes through to SolidCraft
        if (multiTouchActive || activeTouchCount > 1) return;

        e.preventDefault();
        e.stopImmediatePropagation();
        activeTouchPointerId = e.pointerId;
        activeTouchModeAtStart = touchMode;
        activeTouchCoords = {
            clientX: e.clientX,
            clientY: e.clientY,
            screenX: e.screenX,
            screenY: e.screenY
        };

        if (touchMode === 'orbit') {
            beginOrbitDrag(canvas, e);
        } else if (touchMode === 'pan') {
            beginPanDrag(canvas, e);
        } else if (touchMode === 'right') {
            dispatchPointer(canvas, 'pointermove', e, -1, 0, false, 'mouse');
            dispatchMouse(canvas, 'mousemove', e, 0, 0, false);
            dispatchPointer(canvas, 'pointerdown', e, 2, 2, false, 'mouse');
            dispatchMouse(canvas, 'mousedown', e, 2, 2, false);
        } else {
            // 'select' mode: full dual PointerEvent + MouseEvent
            dispatchPointer(canvas, 'pointermove', e, -1, 0, false, 'mouse');
            dispatchMouse(canvas, 'mousemove', e, 0, 0, false);
            dispatchPointer(canvas, 'pointerdown', e, 0, 1, false, 'mouse');
            dispatchMouse(canvas, 'mousedown', e, 0, 1, false);
        }
    }, true);

    // PointerMove: handle S Pen Air View hover, barrel orbit drag, tip drag, and 1-finger drag
    window.addEventListener('pointermove', function (e) {
        if (e.__apkSynthetic) return;

        // ---- S Pen ----
        if (e.pointerType === 'pen' && (isCanvasTarget(e.target) || penDown || penBarrelSession)) {
            lastPenTimeMs = performance.now();
            const canvas = getCanvas(e.target);

            if (penBarrelSession) {
                e.preventDefault();
                e.stopImmediatePropagation();
                if (!penBarrelSession.orbiting) {
                    const dx = e.clientX - penBarrelSession.startX;
                    const dy = e.clientY - penBarrelSession.startY;
                    if (dx * dx + dy * dy > 36) { // > 6px deadzone
                        penBarrelSession.orbiting = true;
                        beginOrbitDrag(penBarrelSession.canvas, {
                            clientX: penBarrelSession.startX,
                            clientY: penBarrelSession.startY,
                            screenX: penBarrelSession.screenX,
                            screenY: penBarrelSession.screenY
                        });
                        moveOrbitDrag(penBarrelSession.canvas, e);
                    }
                } else {
                    moveOrbitDrag(penBarrelSession.canvas, e);
                }
                return;
            }

            if (e.buttons === 0) {
                // Air View hover on S23 Ultra: let native PointerEvent pass through,
                // and mirror mousemove so faces/edges highlight & snap previews show.
                dispatchMouse(canvas, 'mousemove', e, 0, 0, false);
            } else if ((e.buttons & 1) !== 0) {
                dispatchMouse(canvas, 'mousemove', e, 0, 1, false);
            }
            return;
        }

        // ---- 1-Finger Synthetic Drag ----
        if (activeTouchPointerId === null || e.pointerId !== activeTouchPointerId) return;
        e.preventDefault();
        e.stopImmediatePropagation();
        activeTouchCoords = {
            clientX: e.clientX,
            clientY: e.clientY,
            screenX: e.screenX,
            screenY: e.screenY
        };
        const canvas = getCanvas(e.target);

        if (activeTouchModeAtStart === 'orbit') {
            moveOrbitDrag(canvas, e);
        } else if (activeTouchModeAtStart === 'pan') {
            movePanDrag(canvas, e);
        } else if (activeTouchModeAtStart === 'right') {
            dispatchPointer(canvas, 'pointermove', e, -1, 2, false, 'mouse');
            dispatchMouse(canvas, 'mousemove', e, 2, 2, false);
        } else {
            dispatchPointer(canvas, 'pointermove', e, -1, 1, false, 'mouse');
            dispatchMouse(canvas, 'mousemove', e, 0, 1, false);
        }
    }, true);

    function endPointer(e) {
        if (e.__apkSynthetic) return;

        // ---- S Pen ----
        if (e.pointerType === 'pen' && (penDown || penBarrelSession || isCanvasTarget(e.target))) {
            lastPenTimeMs = performance.now();
            const canvas = getCanvas(e.target);

            if (penBarrelSession) {
                e.preventDefault();
                e.stopImmediatePropagation();
                const session = penBarrelSession;
                penBarrelSession = null;
                penDown = false;
                if (session.orbiting) {
                    endOrbitDrag(session.canvas, e);
                } else {
                    // Quick tap while holding S Pen button = Right-Click context menu
                    dispatchPointer(session.canvas, 'pointermove', e, -1, 0, false, 'mouse');
                    dispatchMouse(session.canvas, 'mousemove', e, 0, 0, false);
                    dispatchPointer(session.canvas, 'pointerdown', e, 2, 2, false, 'mouse');
                    dispatchMouse(session.canvas, 'mousedown', e, 2, 2, false);
                    dispatchPointer(session.canvas, 'pointerup', e, 2, 0, false, 'mouse');
                    dispatchMouse(session.canvas, 'mouseup', e, 2, 0, false);
                    dispatchContextMenu(session.canvas, e);
                }
                return;
            }

            if (penDown) {
                penDown = false;
                dispatchMouse(canvas, 'mouseup', e, 0, 0, false);
            }
            return;
        }

        // ---- 1-Finger Synthetic Drag ----
        if (activeTouchPointerId === null || e.pointerId !== activeTouchPointerId) return;
        e.preventDefault();
        e.stopImmediatePropagation();
        const mode = activeTouchModeAtStart;
        activeTouchPointerId = null;
        activeTouchModeAtStart = null;
        const canvas = getCanvas(e.target);

        if (mode === 'orbit') {
            endOrbitDrag(canvas, e);
        } else if (mode === 'pan') {
            endPanDrag(canvas, e);
        } else if (mode === 'right') {
            dispatchPointer(canvas, 'pointerup', e, 2, 0, false, 'mouse');
            dispatchMouse(canvas, 'mouseup', e, 2, 0, false);
            dispatchContextMenu(canvas, e);
            touchMode = 'select';
            if (window.AndroidBridge && window.AndroidBridge.onTouchModeChanged) {
                window.AndroidBridge.onTouchModeChanged('select');
            }
        } else {
            dispatchPointer(canvas, 'pointerup', e, 0, 0, false, 'mouse');
            dispatchMouse(canvas, 'mouseup', e, 0, 0, false);
        }
    }

    window.addEventListener('pointerup', endPointer, true);
    window.addEventListener('pointercancel', endPointer, true);

    // =========================================================================
    // 5) Blob / Data File Export Bridge to Android Storage Access Framework
    // =========================================================================
    const origClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
        try {
            const href = this.getAttribute('href') || '';
            const download = this.getAttribute('download');
            if (download !== null && (href.startsWith('blob:') || href.startsWith('data:'))) {
                const filename = download || 'solidcraft-export.bin';
                fetch(href)
                    .then(function (r) { return r.blob(); })
                    .then(function (blob) {
                        const reader = new FileReader();
                        reader.onloadend = function () {
                            const res = String(reader.result || '');
                            const idx = res.indexOf(',');
                            const b64 = idx >= 0 ? res.slice(idx + 1) : res;
                            if (window.AndroidBridge && window.AndroidBridge.exportFile) {
                                window.AndroidBridge.exportFile(filename, blob.type || 'application/octet-stream', b64);
                            }
                        };
                        reader.readAsDataURL(blob);
                    })
                    .catch(function () { origClick.apply(this, arguments); });
                return;
            }
        } catch (err) {}
        return origClick.apply(this, arguments);
    };
})();
