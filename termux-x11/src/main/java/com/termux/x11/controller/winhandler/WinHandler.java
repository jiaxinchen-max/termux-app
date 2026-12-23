package com.termux.x11.controller.winhandler;

import com.termux.x11.LorieViewRuntimeApi;
import com.termux.x11.ProgramViewport;

import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.termux.x11.controller.core.StringUtils;
import com.termux.x11.controller.inputcontrols.ExternalController;
import com.termux.x11.controller.inputcontrols.GamepadState;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.concurrent.Executors;

public class WinHandler {
    private static final String TAG = "WinHandler";
    private static final short SERVER_PORT = 7947;
    private static final short CLIENT_PORT = 7946;
    private static final short DEFAULT_PACKET_LENGTH = 64;
    private static final short GAMEPAD_PACKET_LENGTH = 256;
    private volatile DatagramSocket socket;
    protected final ByteBuffer sendData = ByteBuffer.allocate(GAMEPAD_PACKET_LENGTH).order(ByteOrder.LITTLE_ENDIAN);
    protected final ByteBuffer receiveData = ByteBuffer.allocate(DEFAULT_PACKET_LENGTH+1).order(ByteOrder.LITTLE_ENDIAN);
    private final DatagramPacket sendPacket = new DatagramPacket(sendData.array(), sendData.capacity());
    private final DatagramPacket receivePacket = new DatagramPacket(receiveData.array(), receiveData.capacity());
    private final ArrayDeque<Runnable> actions = new ArrayDeque<>();
    private final WinHandlerHandshake handshake = new WinHandlerHandshake();
    private volatile boolean running = false;
    private boolean stopped;
    private final WineTextClient textClient = new WineTextClient(packet -> {
        DatagramSocket owner=socket;
        if(!running || owner==null || owner.isClosed())throw new IOException("Wine text channel closed");
        owner.send(new DatagramPacket(packet,packet.length,InetAddress.getByName("127.0.0.1"),CLIENT_PORT));
    });
    private volatile OnGetProcessInfoListener onGetProcessInfoListener;
    private InetAddress localhost;
    protected final LorieViewRuntimeApi.WinHandlerHost host;
    public final GamepadHandler gamepadHandler = new GamepadHandler(this);

    public WinHandler(LorieViewRuntimeApi.WinHandlerHost host) {
        this.host = host;
    }

    private boolean sendPacket(int port) {
        return sendPacket(port, DEFAULT_PACKET_LENGTH);
    }

    protected boolean sendPacket(int port, int packetLength) {
        try {
            int size = sendData.position();
            if (size == 0) return false;
            DatagramSocket owner = socket;
            if (owner == null || owner.isClosed()) return false;
            sendPacket.setAddress(localhost);
            sendPacket.setPort(port);
            sendPacket.setLength(packetLength);
            owner.send(sendPacket);
            sendPacket.setLength(DEFAULT_PACKET_LENGTH);
            return true;
        }
        catch (IOException e) {
            return false;
        }
    }

    public void exec(String command) {
        command = command.trim();
        if (command.isEmpty()) return;
        String[] cmdList = command.split(" ", 2);
        final String filename = cmdList[0];
        final String parameters = cmdList.length > 1 ? cmdList[1] : "";

        addAction(() -> {
            byte[] filenameBytes = filename.getBytes();
            byte[] parametersBytes = parameters.getBytes();

            sendData.rewind();
            sendData.put(RequestCodes.EXEC);
            sendData.putInt(filenameBytes.length + parametersBytes.length + 8);
            sendData.putInt(filenameBytes.length);
            sendData.putInt(parametersBytes.length);
            sendData.put(filenameBytes);
            sendData.put(parametersBytes);
            sendPacket(CLIENT_PORT);
        });
    }

    public void killProcess(final String processName) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.KILL_PROCESS);
            byte[] bytes = processName.getBytes();
            sendData.putInt(bytes.length);
            sendData.put(bytes);
            sendPacket(CLIENT_PORT);
        });
    }

    public void listProcesses() {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.LIST_PROCESSES);
            sendData.putInt(0);

            if (!sendPacket(CLIENT_PORT) && onGetProcessInfoListener != null) {
                onGetProcessInfoListener.onGetProcessInfo(0, 0, null);
            }
        });
    }

    public void setProcessAffinity(final String processName, final int affinityMask) {
        addAction(() -> {
            byte[] bytes = processName.getBytes();
            sendData.rewind();
            sendData.put(RequestCodes.SET_PROCESS_AFFINITY);
            sendData.putInt(9 + bytes.length);
            sendData.putInt(0);
            sendData.putInt(affinityMask);
            sendData.put((byte)bytes.length);
            sendData.put(bytes);
            sendPacket(CLIENT_PORT);
        });
    }

    public void setProcessAffinity(final int pid, final int affinityMask) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.SET_PROCESS_AFFINITY);
            sendData.putInt(9);
            sendData.putInt(pid);
            sendData.putInt(affinityMask);
            sendData.put((byte)0);
            sendPacket(CLIENT_PORT);
        });
    }

    public void mouseEvent(int flags, int dx, int dy, int wheelDelta) {
        if (!handshake.isReady()) return;
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.MOUSE_EVENT);
            sendData.putInt(10);
            sendData.putInt(flags);
            sendData.putShort((short)dx);
            sendData.putShort((short)dy);
            sendData.putShort((short)wheelDelta);
            sendData.put((byte)((flags & MouseEventFlags.MOVE) != 0 ? 1 : 0));
            sendPacket(CLIENT_PORT);
        });
    }

    public void keyboardEvent(byte vkey, int flags) {
        if (!handshake.isReady()) return;
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.KEYBOARD_EVENT);
            sendData.put(vkey);
            sendData.putInt(flags);
            sendPacket(CLIENT_PORT);
        });
    }

    public boolean submitText(Object owner,String text,java.util.function.BooleanSupplier current,
                              WineTextClient.Callback callback) {
        return running && textClient.submit(owner,text,()->running && current.getAsBoolean(),
            result->host.getActivity().runOnUiThread(()->callback.completed(result)));
    }

    public void cancelText(Object owner) { textClient.cancel(owner); }

    public void bringToFront(final String processName) {
        bringToFront(processName, 0);
    }

    public void bringToFront(final String processName, final long handle) {
        addAction(() -> {
            sendData.rewind();
            sendData.put(RequestCodes.BRING_TO_FRONT);
            byte[] bytes = processName.getBytes();
            sendData.putInt(bytes.length);
            sendData.put(bytes);
            sendData.putLong(handle);
            sendPacket(CLIENT_PORT);
        });
    }

    protected void addAction(Runnable action) {
        synchronized (actions) {
            actions.add(action);
            actions.notify();
        }
    }

    public OnGetProcessInfoListener getOnGetProcessInfoListener() {
        return onGetProcessInfoListener;
    }

    public void setOnGetProcessInfoListener(OnGetProcessInfoListener onGetProcessInfoListener) {
        synchronized (actions) {
            this.onGetProcessInfoListener = onGetProcessInfoListener;
        }
    }

    private void startSendThread() {
        Executors.newSingleThreadExecutor().execute(() -> {
            while (running) {
                synchronized (actions) {
                    while (handshake.isReady() && !actions.isEmpty()) actions.poll().run();
                    try {
                        actions.wait();
                    }
                    catch (InterruptedException e) {}
                }
            }
        });
    }

    public synchronized void stop() {
        stopped = true;
        running = false;
        textClient.close();
        host.getActivity().runOnUiThread(() -> { if (!running) host.setProgramViewport(null); });
        gamepadHandler.clearInputClients();

        if (socket != null) {
            socket.close();
            socket = null;
        }

        synchronized (actions) {
            actions.notify();
        }
    }

    /** Whether the Wine end has announced itself, by INIT or by its first gamepad request. */
    boolean isInitReceived() {
        return handshake.isReady();
    }

    private void handleRequest(byte requestCode, final int port) {
        if (handshake.onRequest(requestCode)) {
            Log.i(TAG, requestCode == RequestCodes.INIT ? "INIT received from port " + port
                : "request " + requestCode + " from port " + port + " before INIT: treating the Wine end as ready");
            synchronized (actions) {
                actions.notify();
            }
        }
        switch (requestCode) {
            case RequestCodes.INIT: {
                DatagramSocket owner=socket;
                host.getActivity().runOnUiThread(() -> {
                    if (running && socket==owner) host.setProgramViewport(null);
                });
                break;
            }
            case RequestCodes.GET_PROCESS: {
                OnGetProcessInfoListener listener = onGetProcessInfoListener;
                if (listener == null) return;
                receiveData.position(receiveData.position() + 4);
                int numProcesses = receiveData.getShort();
                int index = receiveData.getShort();
                int pid = receiveData.getInt();
                long memoryUsage = receiveData.getLong();
                int affinityMask = receiveData.getInt();
                boolean wow64Process = receiveData.get() == 1;

                byte[] bytes = new byte[32];
                receiveData.get(bytes);
                String name = StringUtils.fromANSIString(bytes);

                listener.onGetProcessInfo(index, numProcesses, new ProcessInfo(pid, name, memoryUsage, affinityMask, wow64Process));
                break;
            }
            case RequestCodes.GET_GAMEPAD: {
                gamepadHandler.handleGetGamepadRequest(port);
                break;
            }
            case RequestCodes.GET_GAMEPAD_STATE: {
                gamepadHandler.handleGetGamepadStateRequest(port);
                break;
            }
            case RequestCodes.RELEASE_GAMEPAD: {
                gamepadHandler.handleReleaseGamepadRequest(port);
                break;
            }
            case RequestCodes.SET_GAMEPAD_STATE: {
                gamepadHandler.handleSetGamepadStateRequest(port);
                break;
            }
            case RequestCodes.PROGRAM_VIEWPORT: {
                if (port!=CLIENT_PORT || receivePacket.getLength()!=DEFAULT_PACKET_LENGTH
                    || !receivePacket.getAddress().isLoopbackAddress()) return;
                int x=receiveData.getInt(), y=receiveData.getInt();
                int width=receiveData.getInt(), height=receiveData.getInt();
                int rootWidth=receiveData.getInt(), rootHeight=receiveData.getInt();
                boolean reset=(x|y|width|height|rootWidth|rootHeight)==0;
                ProgramViewport viewport=ProgramViewport.create(x,y,width,height,rootWidth,rootHeight);
                if (!reset && viewport==null) return;
                DatagramSocket owner=socket;
                host.getActivity().runOnUiThread(() -> {
                    if (running && socket==owner) host.setProgramViewport(viewport);
                });
                break;
            }
            case RequestCodes.CURSOR_POS_FEEDBACK: {
                receiveData.getShort();
                receiveData.getShort();
                break;
            }
        }
    }

    public synchronized void start() {
        if (stopped || running) return;
        try {
            localhost = InetAddress.getLocalHost();
        }
        catch (UnknownHostException e) {
            try {
                localhost = InetAddress.getByName("127.0.0.1");
            }
            catch (UnknownHostException ex) {}
        }

        running = true;
        startSendThread();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                DatagramSocket server = new DatagramSocket(null);
                synchronized (this) {
                    if (!running) { server.close(); return; }
                    socket = server;
                    server.setReuseAddress(true);
                    server.bind(new InetSocketAddress((InetAddress)null, SERVER_PORT));
                }
                Log.i(TAG, "listening on UDP port " + SERVER_PORT);
                if (gamepadHandler.hasSessionSubscribers()) {
                    // Same game after Activity recreation: Wine did not restart or re-Acquire.
                    handshake.onRequest(RequestCodes.GET_GAMEPAD);
                    gamepadHandler.refreshSessionClients();
                }
                host.getActivity().runOnUiThread(() -> {
                    if (running && socket == server) host.onWinHandlerReady(this);
                });

                while (running) {
                    try {
                        receivePacket.setLength(receiveData.capacity());
                        server.receive(receivePacket);
                        if(receivePacket.getLength()==DEFAULT_PACKET_LENGTH && receivePacket.getPort()==CLIENT_PORT
                            && receivePacket.getAddress().isLoopbackAddress())
                            textClient.receive(receiveData.array(),receivePacket.getLength());
                        // Only this receive thread owns receiveData. Do not hold the send-queue
                        // lock while reading the View: UI layout changes enqueue their releases.
                        receiveData.rewind();
                        byte requestCode = receiveData.get();
                        handleRequest(requestCode, receivePacket.getPort());
                    }
                    catch (IOException e) {
                        // One bad datagram must not end the loop and with it the whole controller bridge.
                        if (!running || server.isClosed()) break;
                        Log.w(TAG, "receive failed: " + e);
                    }
                    catch (RuntimeException e) {
                        Log.w(TAG, "bad request: " + e);
                    }
                }
            }
            catch (IOException e) {
                Log.e(TAG, "cannot listen on UDP port " + SERVER_PORT, e);
            }
        });
    }

    public void sendGamepadState() {
        // Legacy method - delegate to GamepadHandler for proper multi-slot handling
        Log.d("sendGamepadState","port:"+handshake.isReady());
        gamepadHandler.sendGamepadStateForAllControllers();
    }

    public boolean onGenericMotionEvent(MotionEvent event) {
        return gamepadHandler.onGenericMotionEvent(event);
    }

    public void saveGamepadState(GamepadState state) {
        // For backward compatibility - state saving can be added if needed
    }

    public boolean onKeyEvent(KeyEvent event) {
        return gamepadHandler.onKeyEvent(event);
    }

    public byte getDInputMapperType() {
        return gamepadHandler.getDInputMapperType();
    }

    public void setDInputMapperType(byte dinputMapperType) {
        gamepadHandler.setDInputMapperType(dinputMapperType);
    }

    public ExternalController getCurrentController() {
        return gamepadHandler.getCurrentController();
    }
}
