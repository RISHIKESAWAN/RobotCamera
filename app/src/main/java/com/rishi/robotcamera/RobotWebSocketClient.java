package com.rishi.robotcamera;

import android.content.Context;
import android.util.Log;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import java.net.URI;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

public class RobotWebSocketClient extends WebSocketClient {
    private static final String TAG = "RobotWebSocketClient";
    private final ClientConnectionListener connectionListener;
    private final MainActivity mainActivity;
    private static final Random random = new Random();
    private static final Gson gson = new Gson();

    // Simulated robot state
    private static int currentBatteryLevel = 85; // Start with 85% battery
    private static boolean isMoving = false;
    private static String currentLocation = "home";
    private static boolean isCharging = false;

    // Action map to track ongoing actions
    public static final Map<Integer, String> actionMap = new ConcurrentHashMap<>();

    // Interface to notify the service about connection status changes
    public interface ClientConnectionListener {
        void onClientConnect();
        void onClientDisconnect();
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
    private static class RequestId {
        private Integer requestId;
        @Override
        public String toString() {
            return "RequestId{requestId=" + requestId.toString() + "}";
        }
    }

    private static class EnablePose {
        private boolean value;
        @Override
        public String toString() {
            return "EnablePose{value=" + value + "}";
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

    private static class TeleopMessage {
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

    public RobotWebSocketClient(URI serverUri, ClientConnectionListener listener, MainActivity mainActivity) {
        super(serverUri);
        this.connectionListener = listener;
        this.mainActivity = mainActivity;
        Log.i(TAG, "Client created for URI: " + serverUri.toString());
    }

    @Override
    public void onOpen(ServerHandshake handshakedata) {
        Log.i(TAG, "Successfully connected to the RoboHub server.");
        Log.i(TAG, "Server status: " + handshakedata.getHttpStatus() + " " + handshakedata.getHttpStatusMessage());
        if (connectionListener != null) {
            connectionListener.onClientConnect();
        }

        // Send initial status
        sendInitialStatus();
    }

    @Override
    public void onMessage(String message) {
        Log.d(TAG, "CLIENT: Received command from central server: " + message);

        try {
            JsonObject command = JsonParser.parseString(message).getAsJsonObject();
            String path = command.get("path").getAsString();

            switch(path){
                case "/location":
                    handleLocationMessage(message);
                    break;
                case "/location/stop":
                    handleLocationStopMessage(message);
                    break;
                case "/teleop/linear":
                    handleTeleopLinearMessage(message);
                    break;
                case "/teleop/rotate":
                    handleTeleopRotateMessage(message);
                    break;
                case "/teleop/joystick":
                    handleTeleopJoystickMessage(message);
                    break;
                case "/battery":
                    sendBatteryStatusUpdate(currentBatteryLevel);
                    break;
                case "/status":
                    sendStatusUpdate();
                    break;
                default:
                    Log.w(TAG, "Unknown command path: " + path);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error processing message: " + message, e);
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

    // Message Handlers
    private void handleLocationMessage(String message) {
        try {
            LocationMessage locationMessage = gson.fromJson(message, LocationMessage.class);
            if (locationMessage != null) {
                locationMessage.requestId = generateRequestId();
                actionMap.put(locationMessage.requestId, "location");

                if (locationMessage.name != null && !locationMessage.name.isEmpty()) {
                    if (locationMessage.name.equals("Charging Pole")) {
                        Log.i(TAG, "Starting charge sequence");
                        simulateCharging(locationMessage);
                    } else {
                        Log.i(TAG, "Moving to location: " + locationMessage.name);
                        simulateMovementToLocation(locationMessage);
                    }
                } else if (locationMessage.pose != null) {
                    Log.i(TAG, "Moving to pose: " + locationMessage.pose);
                    simulateMovementToPose(locationMessage);
                } else {
                    Log.w(TAG, "Invalid location message - no name or pose");
                    sendLocationStatusUpdate(locationMessage.requestId, "rejected", "No valid target specified");
                }
            }
        } catch (JsonSyntaxException e) {
            Log.e(TAG, "Failed to parse location message: " + message, e);
        }
    }

    private void handleLocationStopMessage(String message) {
        try {
            RequestId requestIdObj = gson.fromJson(message, RequestId.class);
            if (requestIdObj != null && requestIdObj.requestId != null && requestIdObj.requestId > 0) {
                Log.i(TAG, "Stopping action with requestId: " + requestIdObj.requestId);
                actionMap.remove(requestIdObj.requestId);
                isMoving = false;
                sendLocationStatusUpdate(requestIdObj.requestId, "stopped", "Action stopped by user");
            } else {
                Log.w(TAG, "Invalid stop request: " + message);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error handling location stop: " + message, e);
        }
    }

    private void handleTeleopLinearMessage(String message) {
        try {
            TeleopLinearMessage teleopMessage = gson.fromJson(message, TeleopLinearMessage.class);
            if (teleopMessage != null && teleopMessage.action != null) {
                teleopMessage.requestId = generateRequestId();
                Log.i(TAG, "Teleop linear: " + teleopMessage.action + " with velocity: " + teleopMessage.speed);
                simulateTeleopLinear(teleopMessage);
            }
        } catch (JsonSyntaxException e) {
            Log.e(TAG, "Error parsing teleop linear message: " + message, e);
        }
    }

    private void handleTeleopRotateMessage(String message) {
        try {
            TeleopRotateMessage teleopMessage = gson.fromJson(message, TeleopRotateMessage.class);
            if (teleopMessage != null && teleopMessage.action != null) {
                teleopMessage.requestId = generateRequestId();
                Log.i(TAG, "Teleop rotate: " + teleopMessage.action + " with velocity: " + teleopMessage);
                simulateTeleopRotate(teleopMessage);
            }
        } catch (JsonSyntaxException e) {
            Log.e(TAG, "Error parsing teleop rotate message: " + message, e);
        }
    }

    private void handleTeleopJoystickMessage(String message) {
        try {
            TeleopMessage teleopMessage = gson.fromJson(message, TeleopMessage.class);
            if (teleopMessage != null) {
                Log.i(TAG, "Teleop joystick - X: " + teleopMessage + ", Y: " + teleopMessage);
                simulateTeleopJoystick(teleopMessage);
            }
        } catch (JsonSyntaxException e) {
            Log.e(TAG, "Error parsing teleop joystick message: " + message, e);
        }
    }

    // Simulation Methods
    private void simulateMovementToLocation(LocationMessage locationMessage) {
        isMoving = true;
        sendLocationStatusUpdate(locationMessage.requestId, "accepted", "Starting movement to " + locationMessage.name);

        // Simulate movement delay
        new Thread(() -> {
            try {
                Thread.sleep(2000); // 2 second delay
                if (actionMap.containsKey(locationMessage.requestId)) {
                    currentLocation = locationMessage.name;
                    isMoving = false;
                    sendLocationStatusUpdate(locationMessage.requestId, "completed", "Arrived at " + locationMessage.name);
                    actionMap.remove(locationMessage.requestId);
                }
            } catch (InterruptedException e) {
                Log.e(TAG, "Movement simulation interrupted", e);
            }
        }).start();
    }

    private void simulateMovementToPose(LocationMessage locationMessage) {
        isMoving = true;
        sendLocationStatusUpdate(locationMessage.requestId, "accepted", "Starting movement to pose");

        new Thread(() -> {
            try {
                Thread.sleep(3000); // 3 second delay for pose movement
                if (actionMap.containsKey(locationMessage.requestId)) {
                    isMoving = false;
                    sendLocationStatusUpdate(locationMessage.requestId, "completed", "Arrived at target pose");
                    actionMap.remove(locationMessage.requestId);
                }
            } catch (InterruptedException e) {
                Log.e(TAG, "Pose movement simulation interrupted", e);
            }
        }).start();
    }

    private void simulateCharging(LocationMessage locationMessage) {
        isMoving = true;
        isCharging = false;
        sendLocationStatusUpdate(locationMessage.requestId, "accepted", "Moving to charging pole");

        new Thread(() -> {
            try {
                // First move to charging pole
                Thread.sleep(2000);
                if (actionMap.containsKey(locationMessage.requestId)) {
                    isMoving = false;
                    isCharging = true;
                    currentLocation = "Charging Pole";
                    sendLocationStatusUpdate(locationMessage.requestId, "completed", "Connected to charging pole");

                    // Simulate charging
                    while (isCharging && currentBatteryLevel < 100) {
                        Thread.sleep(5000); // Charge every 5 seconds
                        currentBatteryLevel = Math.min(100, currentBatteryLevel + 5);
                        sendBatteryStatusUpdate(currentBatteryLevel);
                        Log.i(TAG, "Charging... Battery: " + currentBatteryLevel + "%");
                    }

                    actionMap.remove(locationMessage.requestId);
                }
            } catch (InterruptedException e) {
                Log.e(TAG, "Charging simulation interrupted", e);
            }
        }).start();
    }

    private void simulateTeleopLinear(TeleopLinearMessage message) {
        sendTeleopStatusUpdate(message.requestId, "accepted", "Linear movement: " + message.action);

        new Thread(() -> {
            try {
                Thread.sleep(500); // Short delay for teleop
                sendTeleopStatusUpdate(message.requestId, "completed", "Linear movement completed");
            } catch (InterruptedException e) {
                Log.e(TAG, "Teleop linear simulation interrupted", e);
            }
        }).start();
    }

    private void simulateTeleopRotate(TeleopRotateMessage message) {
        sendTeleopStatusUpdate(message.requestId, "accepted", "Rotation: " + message.action);

        new Thread(() -> {
            try {
                Thread.sleep(500); // Short delay for teleop
                sendTeleopStatusUpdate(message.requestId, "completed", "Rotation completed");
            } catch (InterruptedException e) {
                Log.e(TAG, "Teleop rotate simulation interrupted", e);
            }
        }).start();
    }

    private void simulateTeleopJoystick(TeleopMessage message) {
        Log.i(TAG, "Joystick control - X: " + message + ", Y: " + message);
        // For joystick, we don't need to send status updates as it's continuous
    }

    // Status Update Methods
    private void sendInitialStatus() {
        sendBatteryStatusUpdate(currentBatteryLevel);
        sendStatusUpdate();
    }

    private void sendLocationStatusUpdate(int requestId, String status, String message) {
        JsonObject statusUpdate = new JsonObject();
        statusUpdate.addProperty("type", "location_status");
        statusUpdate.addProperty("requestId", requestId);
        statusUpdate.addProperty("status", status);
        statusUpdate.addProperty("message", message);
        statusUpdate.addProperty("currentLocation", currentLocation);
        statusUpdate.addProperty("isMoving", isMoving);

        send(gson.toJson(statusUpdate));
        Log.i(TAG, "Sent location status: " + status + " - " + message);
    }

    private void sendTeleopStatusUpdate(int requestId, String status, String message) {
        JsonObject statusUpdate = new JsonObject();
        statusUpdate.addProperty("type", "teleop_status");
        statusUpdate.addProperty("requestId", requestId);
        statusUpdate.addProperty("status", status);
        statusUpdate.addProperty("message", message);

        send(gson.toJson(statusUpdate));
        Log.i(TAG, "Sent teleop status: " + status + " - " + message);
    }

    private void sendBatteryStatusUpdate(int batteryLevel) {
        JsonObject batteryUpdate = new JsonObject();
        batteryUpdate.addProperty("type", "battery_status");
        batteryUpdate.addProperty("level", batteryLevel);
        batteryUpdate.addProperty("isCharging", isCharging);

        send(gson.toJson(batteryUpdate));
        Log.i(TAG, "Sent battery status: " + batteryLevel + "% (charging: " + isCharging + ")");
    }

    private void sendStatusUpdate() {
        JsonObject statusUpdate = new JsonObject();
        statusUpdate.addProperty("type", "robot_status");
        statusUpdate.addProperty("currentLocation", currentLocation);
        statusUpdate.addProperty("isMoving", isMoving);
        statusUpdate.addProperty("isCharging", isCharging);
        statusUpdate.addProperty("batteryLevel", currentBatteryLevel);
        statusUpdate.addProperty("activeActions", actionMap.size());

        send(gson.toJson(statusUpdate));
        Log.i(TAG, "Sent general status update");
    }

    private static int generateRequestId() {
        return random.nextInt(Integer.MAX_VALUE) + 1;
    }

    // Public methods for external control
    public void stopCharging() {
        isCharging = false;
        Log.i(TAG, "Charging stopped");
    }

    public int getCurrentBatteryLevel() {
        return currentBatteryLevel;
    }

    public boolean isMoving() {
        return isMoving;
    }

    public boolean isCharging() {
        return isCharging;
    }

    public String getCurrentLocation() {
        return currentLocation;
    }
}