package com.rishi.robotcamera;
import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraEnumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SessionDescription;
import org.webrtc.SdpObserver;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class CameraWebSocketClient extends WebSocketClient {
    private static final String TAG = "CameraWebSocketClient";
    private PeerConnection peerConnection;
    private final EglBase.Context eglBaseContext;
    private final Context applicationContext;
    private VideoSource videoSource;
    private VideoTrack videoTrack;
    private PeerConnectionFactory peerConnectionFactory;
    private CameraVideoCapturer videoCapturer;
    private SurfaceTextureHelper surfaceTextureHelper;
    private List<IceCandidate> localIceCandidates = new CopyOnWriteArrayList<>();
    private static final String TURN_SECRET = "your_shared_secret";
    //private static final String TURN_REALM = "dev.nurse-app.xyz";
    private static final String TURN_REALM = "stun.dev.robohub.io";
    public CameraWebSocketClient(URI serverUri, EglBase.Context eglBaseContext,Context applicationContext) {
        super(serverUri);
        this.eglBaseContext = eglBaseContext;
        this.applicationContext = applicationContext; // Initialize context
    }
    @Override
    public void onOpen(ServerHandshake handshakedata) {
        Log.d(TAG, "Camera WebSocket connected");
        initializePeerConnection();
    }
    @Override
    public void onMessage(String message) {
        Log.d(TAG, "Received message: " + message);
        try {
            JSONObject json = new JSONObject(message);
            String type = json.getString("type");

            if (type.equals("sdp")) {
                handleSdpMessage(json);
            } else if (type.equals("ice_candidate")) {
                handleIceCandidateMessage(json);
            }
        } catch (JSONException e) {
            Log.e(TAG, "Error parsing WebRTC message", e);
        }
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        Log.d(TAG, "Camera WebSocket closed: " + reason);
        cleanup();
    }

    @Override
    public void onError(Exception ex) {
        Log.e(TAG, "Camera WebSocket error", ex);
    }
    private void initializePeerConnection() {
        PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(applicationContext)
                        .createInitializationOptions());

        PeerConnectionFactory.Options options = new PeerConnectionFactory.Options();
        peerConnectionFactory = PeerConnectionFactory.builder()
                .setOptions(options)
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(
                        eglBaseContext, true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBaseContext))
                .createPeerConnectionFactory();

        createVideoSource();
        createPeerConnection();
    }
    private void createVideoSource() {
        videoSource = peerConnectionFactory.createVideoSource(false);
        videoCapturer = createCameraCapturer();
        surfaceTextureHelper = SurfaceTextureHelper.create(
                "CameraTexture", eglBaseContext);
        videoCapturer.initialize(surfaceTextureHelper,
                applicationContext,
                videoSource.getCapturerObserver());
        videoCapturer.startCapture(320, 240, 25 );
        videoTrack = peerConnectionFactory.createVideoTrack("robot_camera", videoSource);
    }
    private CameraVideoCapturer createCameraCapturer() {
        CameraEnumerator enumerator = new Camera2Enumerator(applicationContext);
        String[] deviceNames = enumerator.getDeviceNames();
        for (String deviceName : deviceNames) {
            if (enumerator.isFrontFacing(deviceName)) {
                return enumerator.createCapturer(deviceName, null);
            }
        }
        // Fallback to any available camera
        for (String deviceName : deviceNames) {
            if (!enumerator.isFrontFacing(deviceName)) {
                return enumerator.createCapturer(deviceName, null);
            }
        }

        throw new RuntimeException("No camera found");
    }
    private void createPeerConnection() {
        TurnCredentials turnCredentials = generateTurnCredentials(TURN_SECRET, TURN_REALM);
        Log.d(TAG, "Generated TURN Username: " + turnCredentials.username);

        List<PeerConnection.IceServer> iceServers = new ArrayList<>();
        // Add TURN server with generated credentials
//        iceServers.add(PeerConnection.IceServer.builder("turn:dev.nurse-app.xyz:3478")
//                .setUsername(turnCredentials.username)
//                .setPassword(turnCredentials.credential)
//                .createIceServer());
        iceServers.add(PeerConnection.IceServer.builder("turn:stun.dev.robohub.io:3478")
                .setUsername(turnCredentials.username)
                .setPassword(turnCredentials.credential)
                .createIceServer());
        // Add STUN server (no credentials needed)
        iceServers.add(PeerConnection.IceServer.builder("stun:stun.dev.robohub.io:3478").createIceServer());
        PeerConnection.RTCConfiguration rtcConfig = new PeerConnection.RTCConfiguration(iceServers);
        peerConnection = peerConnectionFactory.createPeerConnection(
                rtcConfig,
                new PeerConnection.Observer() {
                    @Override
                    public void onIceCandidate(IceCandidate iceCandidate) {
                        Log.d(TAG, "Local ICE candidate generated: " + iceCandidate.sdp);
                        localIceCandidates.add(iceCandidate);
                        sendIceCandidateReply(iceCandidate);
                    }
                    @Override
                    public void onAddStream(MediaStream mediaStream) {}
                    // Implement other required methods with empty bodies
                    @Override
                    public void onIceCandidatesRemoved(IceCandidate[] iceCandidates) {
                        Log.d(TAG, "ICE candidates removed: " + iceCandidates.length);
                    }
                    @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
                    @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {}
                    @Override public void onIceConnectionReceivingChange(boolean receiving) {}
                    @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {}
                    @Override public void onRenegotiationNeeded() {}
                    @Override public void onDataChannel(DataChannel dataChannel) {}
                    @Override public void onRemoveStream(MediaStream mediaStream) {}

                });
        // Create and add local stream
//            MediaStream mediaStream = peerConnectionFactory.createLocalMediaStream("robot_stream");
//            mediaStream.addTrack(videoTrack);
//            peerConnection.addStream(mediaStream);
        peerConnection.addTrack(videoTrack, Collections.singletonList("robot_stream"));
    }
    private void handleSdpMessage(JSONObject message) throws JSONException {
        JSONObject data = message.getJSONObject("data");
        String sdp = data.getString("sdp");
        SessionDescription offer = new SessionDescription(
                SessionDescription.Type.OFFER, sdp);

        peerConnection.setRemoteDescription(new SimpleSdpObserver() {
            @Override
            public void onSetSuccess() {
                super.onSetSuccess();
                // Create answer after successfully setting remote description
                createAndSendAnswer();
            }
        }, offer);
    }
    private void createAndSendAnswer() {
        MediaConstraints constraints = new MediaConstraints();
        peerConnection.createAnswer(new SimpleSdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sessionDescription) {
                super.onCreateSuccess(sessionDescription);

                peerConnection.setLocalDescription(new SimpleSdpObserver() {
                    @Override
                    public void onSetSuccess() {
                        super.onSetSuccess();
                        // Send the answer after setting local description
                        sendSdpAnswer(sessionDescription);
                    }
                }, sessionDescription);
            }
        }, constraints);
    }
    private void sendSdpAnswer(SessionDescription answer) {
        try {
            JSONObject message = new JSONObject();
            message.put("type", "sdp_reply");
            message.put("data", new JSONObject()
                    .put("type", "answer")
                    .put("sdp", answer.description));
            send(message.toString());
            Log.d(TAG, "Sent SDP answer");
        } catch (JSONException e) {
            Log.e(TAG, "Error creating answer message", e);
        }
    }
    private void handleIceCandidateMessage(JSONObject message) throws JSONException {
        JSONObject data = message.getJSONObject("data");
        IceCandidate candidate = new IceCandidate(
                data.getString("sdpMid"),
                data.getInt("sdpMLineIndex"),
                data.getString("candidate"));

        peerConnection.addIceCandidate(candidate);
        Log.d(TAG, "Added remote ICE candidate");
        for (IceCandidate localCandidate : localIceCandidates) {
                sendIceCandidateReply(localCandidate); // Send each stored candidate
        }
        localIceCandidates.clear();
    }
    private void sendIceCandidateReply(IceCandidate localCandidateToSend) {
        // Send our own ICE candidate as a reply to the received one
        try {
            JSONObject message = new JSONObject();
            message.put("type", "ice_candidate_reply");
            message.put("data", new JSONObject()
                    .put("candidate", localCandidateToSend.sdp)
                    .put("sdpMid", localCandidateToSend.sdpMid)
                    .put("sdpMLineIndex", localCandidateToSend.sdpMLineIndex));
            send(message.toString());
            Log.d(TAG, "Sent ICE candidate reply: " + localCandidateToSend.sdp);
        } catch (JSONException e) {
            Log.e(TAG, "Error creating ICE candidate reply message", e);
        }
    }
    private static class TurnCredentials {
        String username;
        String credential;
        TurnCredentials(String username, String credential) {
            this.username = username;
            this.credential = credential;
        }
    }
    private TurnCredentials generateTurnCredentials(String secret, String realm) {
        long ttl = 3600; // Time-to-live in seconds (1 hour)
        long currentTime = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
        String username = String.valueOf(currentTime + ttl); // Timestamp + TTL
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            SecretKeySpec secretKeySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1");
            mac.init(secretKeySpec);
            byte[] rawHmac = mac.doFinal(username.getBytes(StandardCharsets.UTF_8));
            String credential = Base64.encodeToString(rawHmac, Base64.NO_WRAP); // NO_WRAP for single-line output
            return new TurnCredentials(username, credential);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            Log.e(TAG, "Error generating TURN credentials: " + e.getMessage());
            e.printStackTrace();
            return new TurnCredentials("", ""); // Return empty on error
        }
    }
    private void cleanup() {
        if (videoCapturer != null) {
            try {
                videoCapturer.stopCapture();
                videoCapturer.dispose();
            } catch (InterruptedException e) {
                Log.e(TAG, "Error stopping camera capturer", e);
            }
            videoCapturer = null;
        }
        if (surfaceTextureHelper != null) {
            surfaceTextureHelper.dispose();
            surfaceTextureHelper = null;
        }
        if (peerConnection != null) {
            peerConnection.close();
            peerConnection = null;
        }
        if (peerConnectionFactory != null) {
            peerConnectionFactory.dispose();
            peerConnectionFactory = null;
        }
    }

    private class SimpleSdpObserver implements SdpObserver {
        @Override
        public void onCreateSuccess(SessionDescription sessionDescription) {
            Log.d(TAG, "SDP creation success: " + sessionDescription.type);
        }
        @Override
        public void onSetSuccess() {
            Log.d(TAG, "SDP set success");
        }
        @Override
        public void onCreateFailure(String error) {
            Log.e(TAG, "SDP creation failure: " + error);
        }
        @Override
        public void onSetFailure(String error) {
            Log.e(TAG, "SDP set failure: " + error);
        }
    }
}