package com.dimadesu.bondbunny;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dimadesu.bondbunny.moblink.ThermalState;
import com.dimadesu.bondbunny.srtlalib.R;

import java.util.List;
import java.util.Locale;

/**
 * Self-contained view that polls native SRTLA stats every second and renders them.
 *
 * <p>Embed directly in any layout:</p>
 * <pre>
 * <com.dimadesu.bondbunny.SrtlaStatsView
 *     android:id="@+id/srtla_stats"
 *     android:layout_width="match_parent"
 *     android:layout_height="wrap_content" />;
 * </pre>
 *
 * <p>Call {@link #startStatsUpdates()} in your Activity's {@code onResume()} and
 * {@link #stopStatsUpdates()} in {@code onPause()}.</p>
 */
public final class SrtlaStatsView extends LinearLayout {

    private static final String TAG = "SrtlaStatsView";

    private TextView textTotalBitrate;
    private LinearLayout connectionsContainer;
    private TextView textNoConnections;

    // Relay rendering
    private LinearLayout relaysSection;
    private TextView textRelaysTitle;
    private LinearLayout relaysContainer;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable statsUpdateRunnable;
    private OnServiceStoppedListener onServiceStoppedListener;

    /**
     * Callback fired when the polling loop detects that the native SRTLA service
     * is no longer running.  The host Activity can use this to update button state, etc.
     */
    public interface OnServiceStoppedListener {
        void onServiceStopped();
    }

    public void setOnServiceStoppedListener(OnServiceStoppedListener listener) {
        this.onServiceStoppedListener = listener;
    }

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    public SrtlaStatsView(Context context) {
        super(context);
        init(context);
    }

    public SrtlaStatsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SrtlaStatsView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        LayoutInflater.from(context).inflate(R.layout.srtla_stats_view, this, true);
        textTotalBitrate     = findViewById(R.id.text_total_bitrate);
        connectionsContainer = findViewById(R.id.connections_container);
        textNoConnections    = findViewById(R.id.text_no_connections);
        relaysSection        = findViewById(R.id.relays_section);
        textRelaysTitle      = findViewById(R.id.text_relays_title);
        relaysContainer      = findViewById(R.id.relays_container);
        clearConnectionsDisplay();
    }

    // -------------------------------------------------------------------------
    // Relay rendering
    // -------------------------------------------------------------------------

    /**
     * Update the relay list shown at the top of this view.
     *
     * <p>Call this whenever the relay list changes.  When {@code relays} is empty
     * (or null), the relay section is hidden entirely so the view looks the same
     * as before Moblink was introduced.</p>
     */
    public void setRelays(List<SrtlaEngine.RelayInfo> relays) {
        if (relays == null || relays.isEmpty()) {
            relaysSection.setVisibility(View.GONE);
            return;
        }

        relaysSection.setVisibility(View.VISIBLE);
        textRelaysTitle.setText("Moblink Relays (" + relays.size() + ")");
        relaysContainer.removeAllViews();

        LayoutInflater inflater = LayoutInflater.from(getContext());
        for (SrtlaEngine.RelayInfo relay : relays) {
            View row = inflater.inflate(R.layout.relay_item, relaysContainer, false);

            TextView nameView = row.findViewById(R.id.relay_name);
            StringBuilder label = new StringBuilder();
            label.append("\u2022 ");
            label.append(relay.name == null || relay.name.isEmpty() ? "Relay" : relay.name);
            if (relay.tunnelActive) {
                label.append(" (tunneled)");
            }
            nameView.setText(label.toString());

            TextView batteryView = row.findViewById(R.id.relay_battery);
            if (relay.battery != null) {
                batteryView.setText(relay.battery + "%");
                batteryView.setVisibility(View.VISIBLE);
            } else {
                batteryView.setVisibility(View.GONE);
            }

            TextView thermalView = row.findViewById(R.id.relay_thermal);
            String thermalIcon = thermalLabel(relay.thermal);
            if (thermalIcon != null) {
                thermalView.setText(thermalIcon);
                thermalView.setVisibility(View.VISIBLE);
            } else {
                thermalView.setVisibility(View.GONE);
            }

            relaysContainer.addView(row);
        }
    }

    private static String thermalLabel(ThermalState t) {
        if (t == null) return null;
        switch (t) {
            case WHITE:  return "\uD83D\uDFE2"; // green circle
            case YELLOW: return "\uD83D\uDFE1"; // yellow circle
            case RED:    return "\uD83D\uDD34"; // red circle
            default:     return null;
        }
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    public void startStatsUpdates() {
        Log.i(TAG, "Starting stats updates");
        
        // Stop any existing stats updates first to avoid multiple concurrent loops
        if (statsUpdateRunnable != null) {
            uiHandler.removeCallbacks(statsUpdateRunnable);
        }
        
        statsUpdateRunnable = new Runnable() {
            private boolean wasRunning = false;

            @Override
            public void run() {
                try {
                    boolean isRunning = NativeSrtlaJni.isRunningSrtlaNative();
                    if (isRunning) {
                        wasRunning = true;
                        updateConnectionStats();
                    } else {
                        updateConnectionStats();
                        if (wasRunning) {
                            wasRunning = false;
                            Log.i(TAG, "Service stopped, firing onServiceStopped");
                            if (onServiceStoppedListener != null) {
                                onServiceStoppedListener.onServiceStopped();
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error in stats update loop", e);
                    clearConnectionsDisplay();
                }
                uiHandler.postDelayed(this, 1000); // Keep polling
            }
        };
        // Run immediately so views are populated before first layout/scroll restore
        statsUpdateRunnable.run();
    }
    
    public void stopStatsUpdates() {
        Log.i(TAG, "stopStatsUpdates called - nativeRunning=" + NativeSrtlaJni.isRunningSrtlaNative());
        if (statsUpdateRunnable != null) {
            uiHandler.removeCallbacks(statsUpdateRunnable);
        }
        // Always clear stats when explicitly stopping updates
        Log.i(TAG, "Clearing stats display");
        clearConnectionsDisplay();
    }

    // -------------------------------------------------------------------------
    // Stats update
    // -------------------------------------------------------------------------

    private void updateConnectionStats() {
        // Check if native SRTLA is running and show its stats instead
        if (NativeSrtlaJni.isRunningSrtlaNative()) {
            // First check connection status
            boolean isConnected = NativeSrtlaJni.isConnected();
            boolean isRetrying = NativeSrtlaJni.isRetrying();
            int retryCount = NativeSrtlaJni.getRetryCount();
            
            // Log the current state for debugging
            Log.i(TAG, String.format("updateConnectionStats: connected=%b, retrying=%b, retryCount=%d", 
                  isConnected, isRetrying, retryCount));
            
            // Get stats - this might return empty string if retrying/connecting
            String nativeStats = NativeSrtlaJni.getAllStats();
            boolean hasStats = nativeStats != null && !nativeStats.isEmpty() && nativeStats.contains("Total bitrate:");
            
            // Log stats state for debugging
            Log.i(TAG, String.format("Stats check: hasStats=%b, statsLen=%d, isEmpty=%b, hasTotalBitrate=%b",
                  hasStats, 
                  nativeStats != null ? nativeStats.length() : -1,
                  nativeStats == null || nativeStats.isEmpty(),
                  nativeStats != null && nativeStats.contains("Total bitrate:")));
            
            // Check retry state first - regardless of isConnected (handles server stops)
            if (isRetrying || retryCount > 0) {
                // Show retry status
                String statusMessage = String.format(Locale.getDefault(), "🔄 Reconnecting... (attempt %d)", retryCount > 0 ? retryCount : 1);
                textTotalBitrate.setText(statusMessage);
                textTotalBitrate.setVisibility(View.VISIBLE);
                
                // Clear connection list
                connectionsContainer.removeAllViews();
                textNoConnections.setVisibility(View.GONE);
                
                Log.i(TAG, "Showing retry UI: " + statusMessage);
            } else if (!isConnected && !hasStats) {
                // Show initial connecting status (not connected, no stats yet)
                String statusMessage = "Connecting to SRTLA receiver...";
                textTotalBitrate.setText(statusMessage);
                textTotalBitrate.setVisibility(View.VISIBLE);
                
                // Clear connection list
                connectionsContainer.removeAllViews();
                textNoConnections.setVisibility(View.GONE);
                
                Log.i(TAG, "Showing connecting UI");
            } else if (hasStats) {
                // We have actual stats to display (even if bitrate is 0)
                parseAndDisplayConnections(nativeStats);
                Log.i(TAG, "Displaying stats");
            } else {
                // Connected but no stats yet - give it a moment
                // This can happen briefly when connections are established but stats not ready
                textTotalBitrate.setText("Waiting for connection stats...");
                textTotalBitrate.setVisibility(View.VISIBLE);
                
                connectionsContainer.removeAllViews();
                textNoConnections.setVisibility(View.GONE);
                
                Log.i(TAG, "Waiting for stats (connected=" + isConnected + ", hasStats=" + hasStats + ")");
            }
        } else {
            // Service not running - clear display
            clearConnectionsDisplay();
        }
    }

    private void parseAndDisplayConnections(String statsText) {
        // Handle empty or no-connection state
        if (statsText == null || statsText.isEmpty() || !statsText.contains("Total bitrate:")) {
            // Don't clear if we're showing a retry/connecting status
            if (textTotalBitrate != null && textTotalBitrate.getVisibility() == View.VISIBLE) {
                String text = textTotalBitrate.getText().toString();
                if (text.contains("Connecting") || text.contains("Reconnecting")) {
                    // Keep the status message, just clear the connection list
                    connectionsContainer.removeAllViews();
                    textNoConnections.setVisibility(View.GONE);
                    return;
                }
            }
            
            clearConnectionsDisplay();
            return;
        }
        
        // Clear existing views
        connectionsContainer.removeAllViews();
        textNoConnections.setVisibility(android.view.View.GONE);
        
        // Parse the stats text to extract connection information
        // Format: "Total bitrate: X.X Mbps\n\nWIFI\n  Bitrate: ... \n  Window: ...\n  Packets in-flight: ...\n\n..."
        String[] sections = statsText.split("\n\n");
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(getContext());
        
        // Extract and display total bitrate from first section
        if (sections.length > 0 && sections[0].startsWith("Total bitrate:")) {
            textTotalBitrate.setText(sections[0]);
            textTotalBitrate.setVisibility(android.view.View.VISIBLE);
        }
        
        for (String section : sections) {
            if (section.trim().isEmpty() || section.startsWith("Total bitrate:")) {
                continue; // Skip empty sections and total bitrate line
            }
            
            // Parse connection section
            try {
                String[] lines = section.trim().split("\n");
                if (lines.length < 5) continue; // Need at least 5 lines: type, bitrate, window, in-flight, rtt
                
                // First line is network type
                String networkType = lines[0].trim();
                
                // Parse bitrate line: "  Bitrate: 45.2 Mbps 45%"
                String bitrateLine = lines[1].trim();
                String bitrate = "N/A";
                String load = "N/A";
                if (bitrateLine.startsWith("Bitrate:")) {
                    String bitrateData = bitrateLine.substring(8).trim(); // Remove "Bitrate:"
                    String[] bitrateParts = bitrateData.split(" ");
                    if (bitrateParts.length >= 2) {
                        bitrate = bitrateParts[0] + " " + bitrateParts[1]; // e.g., "45.2 Mbps"
                    }
                    if (bitrateParts.length >= 3) {
                        load = bitrateParts[2]; // e.g., "45%"
                    }
                }
                
                // Parse window line: "  Window: 15234"
                String windowLine = lines[2].trim();
                int windowSize = 0;
                if (windowLine.startsWith("Window:")) {
                    windowSize = Integer.parseInt(windowLine.substring(7).trim());
                }
                
                // Parse in-flight line: "  Packets in-flight: 125"
                String inFlightLine = lines[3].trim();
                int inFlight = 0;
                if (inFlightLine.startsWith("Packets in-flight:")) {
                    inFlight = Integer.parseInt(inFlightLine.substring(18).trim());
                }
                
                // Parse RTT line: "  RTT: 45 ms" or "  RTT: N/A"
                String rttLine = lines[4].trim();
                String rtt = "N/A";
                if (rttLine.startsWith("RTT:")) {
                    rtt = rttLine.substring(4).trim(); // e.g., "45 ms" or "N/A"
                }
                
                // Determine if connection is active (has bitrate > 0 or in-flight packets)
                boolean isActive = inFlight > 0 || (bitrate != null && !bitrate.equals("0.00 Mbps") && !bitrate.equals("N/A"));
                
                // Create connection item view
                android.view.View connectionView = inflater.inflate(R.layout.connection_item, connectionsContainer, false);
                
                // Set network type with display formatting
                TextView networkTypeView = connectionView.findViewById(R.id.connection_network_type);
                String displayName = networkType.equals("WIFI") ? "WI-FI" : networkType;
                networkTypeView.setText(displayName);
                
                // Set status
                TextView statusView = connectionView.findViewById(R.id.connection_status);
                if (isActive) {
                    statusView.setText("ACTIVE");
                    statusView.setTextColor(android.graphics.Color.parseColor("#28a745"));
                } else {
                    statusView.setText("INACTIVE");
                    statusView.setTextColor(android.graphics.Color.parseColor("#dc3545"));
                }
                
                // Set window bar
                WindowBarView windowBar = connectionView.findViewById(R.id.window_bar);
                windowBar.setWindowData(windowSize, isActive);
                
                // Set stats text
                TextView statsTextView = connectionView.findViewById(R.id.connection_stats_text);
                String statsDisplay = String.format(
                    Locale.getDefault(),
                    "Bitrate: %s  %s\nPackets in-flight: %,d\nRTT: %s\nWindow: %,d / 60,000",
                    bitrate, load, inFlight, rtt, windowSize
                );
                statsTextView.setText(statsDisplay);
                
                // Add view to container
                connectionsContainer.addView(connectionView);
                
            } catch (Exception e) {
                Log.e(TAG, "Error parsing connection section: " + section, e);
            }
        }
        
        // If no connections were added, show the "no connections" message
        if (connectionsContainer.getChildCount() == 0) {
            clearConnectionsDisplay();
        }
    }

    private void clearConnectionsDisplay() {
        // Remove all dynamically added connection views
        connectionsContainer.removeAllViews();
        
        // Hide total bitrate when no connections
        textTotalBitrate.setVisibility(android.view.View.GONE);
        
        // Show the "no connections" message
        textNoConnections.setVisibility(android.view.View.VISIBLE);
        connectionsContainer.addView(textNoConnections);
    }
}
