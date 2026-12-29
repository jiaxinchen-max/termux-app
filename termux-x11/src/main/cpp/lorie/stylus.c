#ifdef HAVE_DIX_CONFIG_H
#include <dix-config.h>
#endif
#include "lorie.h"
#include "dix.h"
#include "inputstr.h"
#include "exevents.h"
#include "events.h"
#include "inpututils.h"
#include "exglobals.h"
#include <X11/extensions/XIproto.h>
#include "xserver-properties.h"
#include "scrnintstr.h"
#include "mi.h"
#include "os.h"
#include <X11/extensions/XI.h>
#include <math.h>
#include <string.h>
#define XI_PEN "TERMUX-X11 PEN"
#define XI_ERASER "TERMUX-X11 ERASER"
extern DeviceIntPtr lorieMouse;
DeviceIntPtr loriePen, lorieEraser;
static DeviceIntPtr activeStylus;
static unsigned activeButtons;
static bool activeProximity;

void lorieResetStylus(void) {
    if (activeStylus) {
        for (unsigned i = 0; i < 3; ++i)
            if (activeButtons & (1u << i))
                QueuePointerEvents(activeStylus, ButtonRelease, i + 1, POINTER_RELATIVE, NULL);
        if (activeProximity && activeStylus != lorieMouse)
            {
                ValuatorMask mask;
                valuator_mask_zero(&mask);
                QueueProximityEvents(activeStylus, ProximityOut, &mask);
            }
    }
    activeStylus = NULL; activeButtons = 0; activeProximity = false;
}

static int
lorieStylusProc(DeviceIntPtr device, int what) {
#define NBUTTONS 3
#define NAXES 6
    Atom btn_labels[NBUTTONS] = { 0 };
    Atom axes_labels[NAXES] = { 0 };
    BYTE map[NBUTTONS + 1] = { 0 };
    int i;

    switch (what) {
        case DEVICE_INIT:
            device->public.on = FALSE;

            for (i = 1; i <= NBUTTONS; i++)
                map[i] = i;

            axes_labels[0] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_X);
            axes_labels[1] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_Y);
            axes_labels[2] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_PRESSURE);
            axes_labels[3] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_TILT_X);
            axes_labels[4] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_TILT_Y);
            axes_labels[5] = XIGetKnownProperty(AXIS_LABEL_PROP_ABS_WHEEL);

            /* Valuators - match the xf86-input-wacom ranges */
            if (!InitProximityClassDeviceStruct(device)
                || !InitValuatorClassDeviceStruct(device, NAXES, axes_labels, GetMotionHistorySize(), Absolute)
                || !InitValuatorAxisStruct(device, 0, axes_labels[0], 0, 0x3FFFF, 10000, 0, 10000, Absolute)
                || !InitValuatorAxisStruct(device, 1, axes_labels[1], 0, 0x3FFFF, 10000, 0, 10000, Absolute)
                || !InitValuatorAxisStruct(device, 2, axes_labels[2], 0, 0xFFFF, 1, 0, 1, Absolute) // pressure
                || !InitValuatorAxisStruct(device, 3, axes_labels[3], -64, 63, 57, 0, 57, Absolute) // tilt x
                || !InitValuatorAxisStruct(device, 4, axes_labels[4], -64, 63, 57, 0, 57, Absolute) // tilt y
                || !InitValuatorAxisStruct(device, 5, axes_labels[5], -900, 899, 1, 0, 1, Absolute) // abs wheel (airbrush) or rotation (artpen)
                || !InitPtrFeedbackClassDeviceStruct(device, (PtrCtrlProcPtr) NoopDDA)
                || !InitButtonClassDeviceStruct(device, NBUTTONS, btn_labels, map))
                return BadValue;

            return Success;

        case DEVICE_ON:
            device->public.on = TRUE;
            return Success;

        case DEVICE_OFF:
        case DEVICE_CLOSE:
            device->public.on = FALSE;
            return Success;
    }

    return BadMatch;
#undef NAXES
#undef NBUTTONS
}

void
lorieSetStylusEnabled(Bool enabled) {
    if (!loriePen && !lorieEraser) { activeStylus = NULL; activeButtons = 0; activeProximity = false; }
    if (!enabled) lorieResetStylus();
    ErrorF("libxserver requested stylus: %d, current loriePen %p, current lorieEraser %p\n", enabled, loriePen, lorieEraser);
    if (enabled) {
        if (loriePen == NULL) {
            loriePen = AddInputDevice(serverClient, lorieStylusProc, TRUE);
            if (!loriePen) return;
            AssignTypeAndName(loriePen, MakeAtom(XI_PEN, sizeof(XI_PEN) - 1, TRUE), "Lorie pen");
            ActivateDevice(loriePen, FALSE);
            EnableDevice(loriePen, TRUE);
            AttachDevice(NULL, loriePen, inputInfo.pointer);
        }
        if (lorieEraser == NULL) {
            lorieEraser = AddInputDevice(serverClient, lorieStylusProc, TRUE);
            if (!lorieEraser) { lorieSetStylusEnabled(FALSE); return; }
            AssignTypeAndName(lorieEraser, MakeAtom(XI_ERASER, sizeof(XI_ERASER) - 1, TRUE), "Lorie eraser");
            ActivateDevice(lorieEraser, FALSE);
            EnableDevice(lorieEraser, TRUE);
            AttachDevice(NULL, lorieEraser, inputInfo.pointer);
        }
    } else {
        if (loriePen != NULL) {
            RemoveDevice(loriePen, TRUE);
            loriePen = NULL;
        }
        if (lorieEraser != NULL) {
            RemoveDevice(lorieEraser, TRUE);
            lorieEraser = NULL;
        }
    }
}


void lorieHandleStylusEvent(const lorieEvent *event) {
    if (!screenInfo.numScreens || !isfinite(event->stylus.x) || !isfinite(event->stylus.y)) return;
    DeviceIntPtr device = event->stylus.mouse ? lorieMouse
        : event->stylus.eraser ? lorieEraser : loriePen;
    if (!device) return;
    if (device != activeStylus) lorieResetStylus();
    activeStylus = device;
    if (!event->stylus.proximity) { lorieResetStylus(); return; }
    ValuatorMask mask;
    valuator_mask_zero(&mask);
    ScreenPtr screen = screenInfo.screens[0];
    double x = fmax(0, fmin(event->stylus.x, screen->width));
    double y = fmax(0, fmin(event->stylus.y, screen->height));
    valuator_mask_set_double(&mask, 0, x);
    valuator_mask_set_double(&mask, 1, y);
    if (device != lorieMouse) {
        valuator_mask_set_double(&mask, 2, event->stylus.pressure);
        valuator_mask_set_double(&mask, 3, event->stylus.tilt_x);
        valuator_mask_set_double(&mask, 4, event->stylus.tilt_y);
        valuator_mask_set_double(&mask, 5, event->stylus.orientation);
        if (!activeProximity) {
            ValuatorMask proximityMask;
            valuator_mask_copy(&proximityMask, &mask);
            valuator_mask_set_double(&proximityMask, 0, x * 0x3ffff / screen->width);
            valuator_mask_set_double(&proximityMask, 1, y * 0x3ffff / screen->height);
            QueueProximityEvents(device, ProximityIn, &proximityMask);
        }
    }
    activeProximity = true;
    QueuePointerEvents(device, MotionNotify, 0,
        POINTER_ABSOLUTE | POINTER_DESKTOP | (device == lorieMouse ? POINTER_NORAW : 0), &mask);
    unsigned next = event->stylus.buttons & 7;
    for (unsigned i = 0; i < 3; ++i)
        if ((next ^ activeButtons) & (1u << i))
            QueuePointerEvents(device, next & (1u << i) ? ButtonPress : ButtonRelease,
                               i + 1, POINTER_RELATIVE, NULL);
    activeButtons = next;
}
