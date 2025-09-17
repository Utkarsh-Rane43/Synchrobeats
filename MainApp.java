// package Synchrobeats;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.net.InetAddress;

public class MainApp extends Application {

    private TextArea log;
    private HostServer host;
    private ClientPlayer client;

    @Override
    public void start(Stage primaryStage) throws Exception {
        primaryStage.setTitle("SynchroBeats - LAN Shared Audio (Host/Client)");

        ToggleGroup modeGroup = new ToggleGroup();
        RadioButton rbHost = new RadioButton("Host (Share system audio)");
        RadioButton rbClient = new RadioButton("Client (Listen)");
        rbHost.setToggleGroup(modeGroup);
        rbClient.setToggleGroup(modeGroup);
        rbHost.setSelected(true);

        Button btnSelectFFmpeg = new Button("Select ffmpeg.exe (optional)");
        Label ffLabel = new Label("ffmpeg: bundled/auto");

        Button btnStart = new Button("Start (Host)");
        Button btnStop = new Button("Stop");
        btnStop.setDisable(true);

        // Host controls
        TextField tfPort = new TextField("55555");
        tfPort.setPrefWidth(90);
        TextField tfControlPort = new TextField("55556");
        tfControlPort.setPrefWidth(90);

        // Client controls
        TextField tfHostIp = new TextField("127.0.0.1");
        tfHostIp.setPrefWidth(140);
        TextField tfClientPort = new TextField("55555");

        Button btnConnect = new Button("Connect (Client)");
        btnConnect.setDisable(true);
        Button btnDisconnect = new Button("Disconnect");
        btnDisconnect.setDisable(true);

        log = new TextArea();
        log.setEditable(false);
        log.setPrefRowCount(12);

        // Layout
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new Insets(10));

        grid.add(rbHost, 0, 0);
        grid.add(new Label("Audio Port:"), 0, 1);
        grid.add(tfPort, 1, 1);
        grid.add(new Label("Control Port:"), 2, 1);
        grid.add(tfControlPort, 3, 1);
        grid.add(btnStart, 0, 2);
        grid.add(btnStop, 1, 2);

        grid.add(new Separator(), 0, 3, 4, 1);

        grid.add(rbClient, 0, 4);
        grid.add(new Label("Host IP:"), 0, 5);
        grid.add(tfHostIp, 1, 5);
        grid.add(new Label("Audio Port:"), 2, 5);
        grid.add(tfClientPort, 3, 5);
        grid.add(btnConnect, 0, 6);
        grid.add(btnDisconnect, 1, 6);

        HBox ffRow = new HBox(8, btnSelectFFmpeg, ffLabel);
        ffRow.setPadding(new Insets(6,0,6,0));
        VBox root = new VBox(8, grid, ffRow, new Label("Log / Status:"), log);
        root.setPadding(new Insets(10));

        Scene scene = new Scene(root, 760, 460);
        primaryStage.setScene(scene);
        primaryStage.show();

        // UI interactions
        modeGroup.selectedToggleProperty().addListener((obs, oldV, newV) -> {
            boolean hostMode = rbHost.isSelected();
            btnStart.setDisable(!hostMode);
            btnConnect.setDisable(hostMode);
        });

        btnSelectFFmpeg.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Select ffmpeg.exe");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("EXE", "*.exe"));
            File f = fc.showOpenDialog(primaryStage);
            if (f != null) {
                HostServer.setFfmpegPath(f.getAbsolutePath());
                ffLabel.setText("ffmpeg: " + f.getName());
                log("ffmpeg set: " + f.getAbsolutePath());
            }
        });

        btnStart.setOnAction(e -> {
            int port = Integer.parseInt(tfPort.getText().trim());
            int cport = Integer.parseInt(tfControlPort.getText().trim());
            try {
                host = new HostServer(port, cport, this::log);
                host.startHosting();
                btnStart.setDisable(true);
                btnStop.setDisable(false);
                log("Hosting started on audio port " + port);
                String ip = InetAddress.getLocalHost().getHostAddress();
                log("Your IP: " + ip);
            } catch (Exception ex) {
                log("Failed to start host: " + ex.getMessage());
                ex.printStackTrace();
            }
        });

        btnStop.setOnAction(e -> {
            if (host != null) {
                host.stopHosting();
                host = null;
                btnStart.setDisable(false);
                btnStop.setDisable(true);
                log("Hosting stopped.");
            }
        });

        btnConnect.setOnAction(e -> {
            String ip = tfHostIp.getText().trim();
            int port = Integer.parseInt(tfClientPort.getText().trim());
            try {
                client = new ClientPlayer(ip, port, this::log);
                client.start();
                btnConnect.setDisable(true);
                btnDisconnect.setDisable(false);
                log("Client started, connecting to " + ip + ":" + port);
            } catch (Exception ex) {
                log("Failed to start client: " + ex.getMessage());
                ex.printStackTrace();
            }
        });

        btnDisconnect.setOnAction(e -> {
            if (client != null) {
                client.stop();
                client = null;
                btnConnect.setDisable(false);
                btnDisconnect.setDisable(true);
                log("Client disconnected.");
            }
        });
    }

    private void log(String s) {
        Platform.runLater(() -> {
            log.appendText(s + "\n");
        });
    }

    @Override
    public void stop() throws Exception {
        if (host != null) host.stopHosting();
        if (client != null) client.stop();
        super.stop();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
