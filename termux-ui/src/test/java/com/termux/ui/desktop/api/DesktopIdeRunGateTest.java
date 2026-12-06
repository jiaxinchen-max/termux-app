package com.termux.ui.desktop.api;

import org.junit.*;
import java.io.IOException;
import static org.junit.Assert.*;

public class DesktopIdeRunGateTest {
    @After public void release(){synchronized(DesktopOperationGate.LOCK){DesktopOperationGate.releaseIdeRun();DesktopOperationGate.releaseArchive();}}
    @Test public void desktopAndArchiveCannotReplaceALinuxRunDisplay()throws Exception {
        synchronized(DesktopOperationGate.LOCK){
            DesktopOperationGate.reserveIdeRun();
            assertThrows(IOException.class,DesktopOperationGate::requireAvailable);
            assertThrows(IOException.class,DesktopOperationGate::reserveArchive);
            DesktopOperationGate.releaseIdeRun();DesktopOperationGate.requireAvailable();
        }
    }
    @Test public void linuxRunCannotReserveDuringDesktopArchive()throws Exception {
        synchronized(DesktopOperationGate.LOCK){DesktopOperationGate.reserveArchive();assertThrows(IOException.class,DesktopOperationGate::reserveIdeRun);}
    }
}
