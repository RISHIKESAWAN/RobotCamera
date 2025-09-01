package com.rishi.robotcamera;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.webrtc.EglBase;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Random;
import java.util.function.LongConsumer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class  MainActivity extends AppCompatActivity implements RobotWebSocketClient.ClientConnectionListener{
    public static MainActivity instance;
    private static final String TAG = "MainActivity";
    private static final int CAMERA_PERMISSION_REQUEST_CODE = 1001;
    private static final int AUDIO_PERMISSION_REQUEST_CODE = 1002;
    private CameraWebSocketClient cameraWebSocketClient;
    private EglBase eglBase;
    private static final String ROBOT_ID = "robot-01";
    private static final String AUTH_KEY = "your_secret_robot_key_123";
    private static final String SERVER_URI = "ws://192.168.0.199:8080/concierge/v1/mandy/" + ROBOT_ID + "/robot_ws?auth_key=" + AUTH_KEY;
    private static final String NGROK_HOST = "dev.robohub.io";
    private static final String CAMERA_SERVER_URI_FORMAT = "wss://%s/concierge/v1/mandy/%s/robot_camera_ws?auth_key=%s";
    // private static final String CAMERA_SERVER_URI_FORMAT = "wss://" + NGROK_HOST +"/concierge/v1/mandy/" + ROBOT_ID  +"/robot_camera_ws?auth_key=" + AUTH_KEY;
    private static final String YOUR_SERVER_IP_OR_DOMAIN = "192.168.0.199";
    private static final String ROBOT_SERVER_URI_FORMAT = "wss://%s/concierge/v1/mandy/%s/robot_ws?auth_key=%s";
    private RobotWebSocketClient robotWebSocketClient;
    private static final Gson gson = new Gson();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main); // Assuming you have an activity_main.xml

        instance = this;
        // Initialize EglBase for WebRTC rendering context
        eglBase = EglBase.create();

        // Check and request permissions
        if (checkAndRequestPermissions()) {
            initializeWebSocketClient();
        } else {
            Log.w(TAG, "Permissions not granted yet. Will initialize after permission callback.");
        }
    }
    private boolean checkAndRequestPermissions() {
        int cameraPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA);
        boolean hasAllPermissions = true;
        if (cameraPermission != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST_CODE);
            hasAllPermissions = false;
        }
        return hasAllPermissions;
    }
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_PERMISSION_REQUEST_CODE || requestCode == AUDIO_PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                Toast.makeText(this, "Permissions granted. Initializing WebRTC client.", Toast.LENGTH_SHORT).show();
                initializeCameraWebSocketClient();
            } else {
                Toast.makeText(this, "Camera and/or Audio permissions denied. Cannot start stream.", Toast.LENGTH_LONG).show();
                finish(); // Or disable functionality
            }
        }
    }
    private void initializeWebSocketClient() {
        initializeCameraWebSocketClient();
        //initializeRobotWebSocketClient();
    }
    private void initializeCameraWebSocketClient() {
        try {
            String fullCameraWebSocketUriString = String.format(CAMERA_SERVER_URI_FORMAT, NGROK_HOST, ROBOT_ID, AUTH_KEY);
            URI cameraUri = new URI(fullCameraWebSocketUriString);
            //URI cameraUri = new URI(CAMERA_SERVER_URI_FORMAT);
            cameraWebSocketClient = new CameraWebSocketClient(cameraUri, eglBase.getEglBaseContext(), getApplicationContext());
            cameraWebSocketClient.connect();
            Log.d(TAG, "Attempting to connect to WebSocket server...");
        } catch (URISyntaxException e) {
            Log.e(TAG, "Invalid WebSocket server URI", e);
            Toast.makeText(this, "Invalid WebSocket server URI", Toast.LENGTH_LONG).show();
        }
    }
    private void initializeRobotWebSocketClient(){
        try {
            String fullRobotWebSocketUriString = String.format(ROBOT_SERVER_URI_FORMAT,NGROK_HOST,ROBOT_ID,AUTH_KEY);
            URI robotUri = new URI(fullRobotWebSocketUriString);
            Log.d(TAG, "URL: " +robotUri);
            robotWebSocketClient = new RobotWebSocketClient(robotUri,
                    new RobotWebSocketClient.ClientConnectionListener() {
                @Override
                public void onClientConnect() {
                    MainActivity.this.onClientConnect();
                }
                @Override
                public void onClientDisconnect() {
                    MainActivity.this.onClientDisconnect();
                }
            });
            robotWebSocketClient.connect();
            Log.d(TAG, "Attempting to connect to Robot WebSocket server at: " + fullRobotWebSocketUriString);

        } catch (URISyntaxException e) {
            Log.e(TAG, "Invalid Robot WebSocket server URI", e);
            Toast.makeText(this, "Invalid Robot WebSocket server URI", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onClientConnect() {
        runOnUiThread(() -> {
            Toast.makeText(MainActivity.this, "Connected to RoboHub server", Toast.LENGTH_SHORT).show();
            Log.i(TAG, "Robot WebSocket client connected successfully");
        });
    }

    @Override
    public void onClientDisconnect() {
        runOnUiThread(() -> {
            Toast.makeText(MainActivity.this, "Disconnected from RoboHub server", Toast.LENGTH_SHORT).show();
            Log.w(TAG, "Robot WebSocket client disconnected");
        });

        // Attempt to reconnect after a delay
        reconnectRobotClient();
    }

    private void reconnectRobotClient() {
        new Thread(() -> {
            try {
                Thread.sleep(5000); // Wait 5 seconds before reconnecting
                if (robotWebSocketClient != null && !robotWebSocketClient.isOpen()) {
                    Log.i(TAG, "Attempting to reconnect robot WebSocket client...");
                    robotWebSocketClient.reconnect();
                }
            } catch (InterruptedException e) {
                Log.e(TAG, "Reconnection attempt interrupted", e);
            }
        }).start();
    }

    public static class RobotWebSocketClient extends WebSocketClient {
        private static final String TAG = "RobotWebSocketClient";
        private final ClientConnectionListener connectionListener;
        private static final Random random = new Random();
        // Interface to notify the service about connection status changes
        public interface ClientConnectionListener {
            void onClientConnect();
            void onClientDisconnect();
        }
        public RobotWebSocketClient(URI serverUri, ClientConnectionListener listener) {
            super(serverUri);
            this.connectionListener = listener;
            Log.i(TAG, "Client created for URI: " + serverUri.toString());
        }
        @Override
        public void onOpen(ServerHandshake handshakedata) {
            Log.i(TAG, "Successfully connected to the RoboHub server.");
            Log.i(TAG, "Server status: " + handshakedata.getHttpStatus() + " " + handshakedata.getHttpStatusMessage());
            if (connectionListener != null) {
                connectionListener.onClientConnect();
            }
        }
        @Override
        public void onMessage(String message) {
            // This is where you will handle commands from the server (e.g., location, teleop)
            Log.d(TAG, "CLIENT: Received command from central server: " + message);
            JsonObject command = JsonParser.parseString(message).getAsJsonObject();
            String path = command.get("path").getAsString();
            switch(path){
                case "/location":
                    LocationMessage locationMessage = gson.fromJson(message, LocationMessage.class);
                    if (locationMessage != null) {
                        locationMessage.requestId = generateRequestId();
                        if(locationMessage.name != null && !locationMessage.name.isEmpty()){
                            if (locationMessage.name.equals("Charging Pole")) {
                                Log.i("Checking", "startCharge is chosen in OnMessage");
                                //I need to print something here and send back message
                            } else {
                                Log.i("Checking", "handleLocationMessage is chosen in OnMessage");
                                handleLocationMessage(locationMessage);
                            }
                        } else if (locationMessage.pose != null){
                              handleLocationMessage(locationMessage);
                        } else{
                            Log.w(TAG, "Received /location command with neither valid name nor pose for robot: " + locationMessage);
                        }
                    } else {
                        Log.e(TAG, "Failed to parse /location message into LocationMessage object: " + message);
                    }
                    break;
                case "/location/stop":
                    RequestId requestIdObj = gson.fromJson(message, RequestId.class);
                    try {
                        if (requestIdObj != null && requestIdObj.requestId != null) {
                            if (requestIdObj.requestId > 0) {
                                handleLocationStopMessage(requestIdObj);
                            } else {
                                Log.w(TAG, "CLIENT: Received /location/stop command with invalid (non-positive) requestId: " + requestIdObj.requestId + ". Full message: " + message);
                            }
                        } else {
                            Log.w(TAG, "CLIENT: Received /location/stop command, but 'requestId' field is missing or null: " + message);
                        }
                    } catch (JsonSyntaxException e){
                        Log.e(TAG, "CLIENT: JSON syntax error when parsing /location/stop message: " + message, e);
                    } catch (Exception e){
                        Log.e(TAG, "CLIENT: An unexpected error occurred while handling /location/stop message: " + message, e);
                    }
                    break;
                case "/teleop/linear":
                    try {
                        TeleopLinearMessage teleopLinearMessage = gson.fromJson(message, TeleopLinearMessage.class);
                        if (teleopLinearMessage != null && teleopLinearMessage.action != null) {
                            teleopLinearMessage.requestId = generateRequestId();
                            handleTeleopLinearMessage(teleopLinearMessage);
                        } else {
                            Log.w(TAG, "CLIENT: Received /teleop/linear command with invalid or missing action: " + message);
                        }
                    } catch (JsonSyntaxException e){
                        Log.e(TAG, "CLIENT: JSON syntax error when parsing /teleop/linear message: " + message, e);
                    }
                    break;
                case "/teleop/rotate":
                    try {
                        TeleopRotateMessage teleopRotateMessage = gson.fromJson(message, TeleopRotateMessage.class);
                        if (teleopRotateMessage != null && teleopRotateMessage.action != null) {
                            teleopRotateMessage.requestId = generateRequestId();
                            handleTeleopRotateMessage(teleopRotateMessage);
                        } else {
                            Log.w(TAG, "CLIENT: Received /teleop/rotate command with invalid or missing action: " + message);
                            // Optionally send a rejected status
                        }
                    } catch (JsonSyntaxException e) {
                        Log.e(TAG, "CLIENT: JSON syntax error when parsing /teleop/rotate message: " + message, e);
                        // Optionally send an error status
                    }
                    break;
                case "/teleop/joystick":
                    try{
                        TeleopMessage teleopMessage = gson.fromJson(message, TeleopMessage.class);
                        teleopMessage.requestId = generateRequestId();
                        handleTeleopMessage(teleopMessage);
                    } catch(JsonSyntaxException e){
                        Log.e(TAG, "CLIENT: JSON syntax error when parsing /teleop/joystick message: " + message, e);
                    }
                    break;
                case "/battery":
                    sendBatterySatusUpdate(65);
                    break;
                case "/status":
                    break;
            }
        }
        @Override
        public void onClose(int code, String reason, boolean remote) {
            Log.e(TAG, "Disconnected from RoboHub server. Code: " + code + ", Reason: " + reason + ", Remote: " + remote);
            if (connectionListener != null) {
                connectionListener.onClientDisconnect();
            }
        }
        @Override
        public void onError(Exception ex) {
            Log.e(TAG, "WebSocket client error!", ex);
        }
        private static int generateRequestId() {
            return random.nextInt(Integer.MAX_VALUE) + 1; // +1 to avoid 0
        }
    }
    static void sendStatusUpdate(String type, int requestId, JsonElement data) {
        if (instance == null) {
            Log.e(TAG, "MainActivity.instance is null. Cannot send status update.");
            return;
        }
        if (instance.robotWebSocketClient == null) {
            Log.e(TAG, "robotWebSocketClient is null. Cannot send status update.");
            return;
        }
        if (!instance.robotWebSocketClient.isOpen()) {
            Log.w(TAG, "robotWebSocketClient is not open. Cannot send status update. State: " + instance.robotWebSocketClient.getReadyState());
            return;
        }
        JsonObject messageToSend = new JsonObject();
        messageToSend.addProperty("type", type);
        if (!type.equals("/battery") &&
                !type.equals("/teleop/linear") &&
                !type.equals("/teleop/rotate") &&
                !type.equals("/teleop/joystick")) {
                messageToSend.addProperty("requestId", requestId);
        }
        messageToSend.add("data", data);
        instance.robotWebSocketClient.send(messageToSend.toString());
        Log.d(TAG, "🚀 CLIENT: Sent status update: " + messageToSend.toString());
    }
    static void sendLocationStatusUpdate(int requestId, String status) {
        JsonObject statusData = new JsonObject();
        statusData.addProperty("status", status);
        Log.d(TAG, "Sending /location status with requestId=" + requestId + ", status=" + status);
        sendStatusUpdate("/location", requestId, statusData);
    }
    static void sendLocationStopStatusUpdate(int requestId, String status){
        JsonObject statusData = new JsonObject();
        statusData.addProperty("status",status);
        sendStatusUpdate("/location/stop",requestId,statusData);
    }
    static void sendBatterySatusUpdate(int batteryLevel){
        JsonObject statusData = new JsonObject();
        statusData.addProperty("frame",batteryLevel);
        sendStatusUpdate("/battery",0,statusData);
    }
    static void sendTeleopRotateStatusUpdate(int requestId, String status){
        JsonObject statusData = new JsonObject();
        statusData.addProperty("status", status);
        if (instance.robotWebSocketClient != null && instance.robotWebSocketClient.isOpen()) {
            sendStatusUpdate("/teleop/rotate", requestId, statusData); // Type is /teleop/rotate
        } else {
            Log.e(TAG, "Cannot send teleop rotate status update: WebSocket client not connected.");
        }
    }
    static void sendTeleopLinearStatusUpdate(int requestId, String status){
        JsonObject statusData = new JsonObject();
        statusData.addProperty("status", status);
        // Assuming 'instance' is a static reference to MainActivity or you pass 'this'
        if (instance.robotWebSocketClient != null && instance.robotWebSocketClient.isOpen()) {
            sendStatusUpdate("/teleop/linear", requestId, statusData);
        } else {
            Log.e(TAG, "Cannot send teleop status update: WebSocket client not connected.");
        }
    }
    static void sendTeleopStatusUpdate(int requestId, String status){
        JsonObject statusData = new JsonObject();
        statusData.addProperty("status", status);
        if (instance.robotWebSocketClient != null && instance.robotWebSocketClient.isOpen()) {
            sendStatusUpdate("/teleop/joystick", requestId, statusData);
        } else {
            Log.e(TAG, "Cannot send teleop status update: WebSocket client not connected.");
        }
    }
    private static final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    public static void handleLocationMessage(LocationMessage locationMessage){
        System.out.println("Received location data: " + locationMessage);
        int requestId = locationMessage.requestId;
        scheduler.schedule(() -> {
            sendLocationStatusUpdate(requestId, "arrived");
        }, 4, TimeUnit.SECONDS);
    }
    public static void handleLocationStopMessage(RequestId requestIdObj){
        int requestId = requestIdObj.requestId;
        scheduler.schedule(() -> {
            sendLocationStopStatusUpdate(requestId, "received");
        }, 4, TimeUnit.SECONDS);
    }
    private static void handleTeleopLinearMessage(TeleopLinearMessage message){

        try {
            switch (message.action) {
                case "goForward":
                    if (message.distance > 0) {
                        Log.i(TAG, "RobotApi: Calling goForward(reqId: " + message.requestId + ", speed: " + message.speed + ", distance: " + message.distance + ")");
                        //RobotApi.getInstance().goForward(message.requestId, message.speed, message.distance, teleopListener);
                        scheduler.schedule(() -> {
                            sendTeleopLinearStatusUpdate(message.requestId, "received");
                        }, 1, TimeUnit.SECONDS);
                    } else {
                        Log.i(TAG, "RobotApi: Calling goForward(reqId: " + message.requestId + ", speed: " + message.speed + ")");
                       // RobotApi.getInstance().goForward(message.requestId, message.speed, teleopListener);
                    }
                    break;
                case "goBackward":
                    if (message.distance > 0) {
                        Log.i(TAG, "RobotApi: Calling goBackward(reqId: " + message.requestId + ", speed: " + message.speed + ", distance: " + message.distance + ")");
                        //RobotApi.getInstance().goBackward(message.requestId, message.speed, message.distance, teleopListener);
                        scheduler.schedule(() -> {
                            sendTeleopLinearStatusUpdate(message.requestId, "received");
                        }, 1, TimeUnit.SECONDS);
                    } else {
                        Log.i(TAG, "RobotApi: Calling goBackward(reqId: " + message.requestId + ", speed: " + message.speed + ")");
                        //RobotApi.getInstance().goBackward(message.requestId, message.speed, teleopListener);
                    }
                    break;
                default:
                    Log.w(TAG, "Unknown linear teleop action: " + message.action);
                    scheduler.schedule(() -> {
                        sendTeleopLinearStatusUpdate(message.requestId, "error");
                    }, 1, TimeUnit.SECONDS);
                    break;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error executing RobotApi linear teleop command: " + e.getMessage(), e);
            scheduler.schedule(() -> {
                sendTeleopLinearStatusUpdate(message.requestId, "error");
            }, 1, TimeUnit.SECONDS);
        }
    }
    private static void handleTeleopRotateMessage(TeleopRotateMessage message){
        try {
            switch (message.action) {
                case "turnLeft":
                    // Use the overload with angle as it's provided in the message
                    Log.i(TAG, "RobotApi: Calling turnLeft(reqId: " + message.requestId+ ", speed: " + message.speed + ", angle: " + message.angle + ")");
                    //RobotApi.getInstance().turnLeft(message.requestId, message.speed, message.angle, rotateListener);
                    scheduler.schedule(() -> {
                        sendTeleopRotateStatusUpdate(message.requestId, "received");
                    }, 1, TimeUnit.SECONDS);
                    break;
                case "turnRight":
                    // Use the overload with angle as it's provided in the message
                    Log.i(TAG, "RobotApi: Calling turnRight(reqId: " + message.requestId+ ", speed: " + message.speed + ", angle: " + message.angle + ")");
                    //RobotApi.getInstance().turnRight(message.requestId, message.speed, message.angle, rotateListener);
                    scheduler.schedule(() -> {
                        sendTeleopRotateStatusUpdate(message.requestId, "received");
                    }, 1, TimeUnit.SECONDS);
                    break;
                default:
                    Log.w(TAG, "Unknown rotate teleop action: " + message.action);
                    scheduler.schedule(() -> {
                        sendTeleopRotateStatusUpdate(message.requestId, "error");
                    }, 1, TimeUnit.SECONDS);
                    break;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error executing RobotApi rotate teleop command: " + e.getMessage(), e);
            scheduler.schedule(() -> {
                sendTeleopRotateStatusUpdate(message.requestId, "error");
            }, 1, TimeUnit.SECONDS);
        }
    }
    private static void handleTeleopMessage(TeleopMessage teleopMessage) {
        scheduler.schedule(() -> {
            sendTeleopStatusUpdate(teleopMessage.requestId, "received");
        }, 1, TimeUnit.SECONDS);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cameraWebSocketClient != null) {
            cameraWebSocketClient.close();
        }
        if (eglBase != null) {
            eglBase.release();
        }
    }
    public static class LocationMessage {
        private String name;
        private Pose pose;
        public int requestId;
        // Getters and setters omitted for brevity
        @Override
        public String toString() {
            return "LocationMessage{name='" + name + "', pose=" + pose + ", requestId=" + requestId + "}";
        }
    }
    // Data model for Pose
    private static class Pose {
        private double x;
        private double y;
        private double z;
        private double angle;
        // Getters and setters omitted for brevity
        @Override
        public String toString() {
            return "Pose{x=" + x + ", y=" + y + ", z=" + z + ", angle=" + angle + "}";
        }
    }
    private static class RequestId {
        private Integer requestId;
        @Override
        public String toString() {
            return "RequestId{requestId=" + requestId.toString() + "}";
        }
    }
    private static class TeleopMessage {
        public int requestId;
        private float forward_speed;
        private float angular_speed;
        // Getters and setters omitted for brevity
        @Override
        public String toString() {
            return "TeleopMessage{forward_speed=" + forward_speed + ", angular_speed=" + angular_speed + "}";
        }
    }
    private static class TeleopLinearMessage {
        public int requestId;
        public String action;
        public float speed;
        public float distance;
    }
    private static class TeleopRotateMessage {

        public int requestId;
        public String action;
        public float speed;
        public float angle;
    }

}
