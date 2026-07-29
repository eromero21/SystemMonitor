package org.readings;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class Main extends Application {
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final DataGather dataGather = new DataGather();
    private final ScheduledExecutorService refreshExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "system-monitor-refresh");
        thread.setDaemon(true);
        return thread;
    });

    private final MetricCard cpuCard = new MetricCard("CPU", true);
    private final MetricCard memoryCard = new MetricCard("Memory", true);
    private final MetricCard swapCard = new MetricCard("Swap", true);
    private final MetricCard processCard = new MetricCard("Processes", false);
    private final Label osLabel = new Label();
    private final Label processorLabel = new Label();
    private final Label uptimeLabel = new Label();
    private final Label updatedLabel = new Label("Waiting for first sample");
    private final TilePane corePane = new TilePane(8, 8);

    private final TableView<DataGather.ProcessSnapshot> processTable = new TableView<>();
    private final TableView<DataGather.FileStoreSnapshot> fileStoreTable = new TableView<>();
    private final TableView<DataGather.NetworkSnapshot> networkTable = new TableView<>();
    private final TableView<DataGather.DiskSnapshot> diskTable = new TableView<>();

    @Override
    public void start(Stage stage) {
        stage.setTitle("System Monitor");
        stage.setScene(new Scene(buildView(), 1180, 760));
        stage.setMinWidth(940);
        stage.setMinHeight(620);
        stage.setOnCloseRequest(event -> refreshExecutor.shutdownNow());
        stage.show();

        refreshExecutor.scheduleAtFixedRate(this::refresh, 0, 1, TimeUnit.SECONDS);
    }

    private BorderPane buildView() {
        configureTables();

        BorderPane root = new BorderPane();
        root.getStyleClass().add("root");
        root.setTop(buildHeader());
        root.setCenter(buildContent());

        String css = getClass().getResource("/styles.css") == null ? null : getClass().getResource("/styles.css").toExternalForm();
        if (css != null) {
            root.getStylesheets().add(css);
        }
        return root;
    }

    private VBox buildHeader() {
        Label title = new Label("System Monitor");
        title.getStyleClass().add("title");

        updatedLabel.getStyleClass().add("muted");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox titleRow = new HBox(12, title, spacer, updatedLabel);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        osLabel.getStyleClass().add("detail");
        processorLabel.getStyleClass().add("detail");
        uptimeLabel.getStyleClass().add("detail");

        VBox header = new VBox(8, titleRow, osLabel, processorLabel, uptimeLabel);
        header.setPadding(new Insets(16, 18, 10, 18));
        return header;
    }

    private SplitPane buildContent() {
        VBox left = new VBox(14, buildMetrics(), buildCpuPanel(), buildStoragePanel());
        left.setPadding(new Insets(8, 8, 16, 18));
        VBox.setVgrow(left.getChildren().get(2), Priority.ALWAYS);

        VBox right = new VBox(14, section("Top Processes", processTable), section("Network", networkTable));
        right.setPadding(new Insets(8, 18, 16, 8));
        VBox.setVgrow(processTable, Priority.ALWAYS);
        VBox.setVgrow(networkTable, Priority.ALWAYS);

        SplitPane splitPane = new SplitPane(left, right);
        splitPane.setDividerPositions(0.55);
        return splitPane;
    }

    private HBox buildMetrics() {
        HBox metrics = new HBox(12, cpuCard, memoryCard, swapCard, processCard);
        metrics.setAlignment(Pos.CENTER_LEFT);
        for (javafx.scene.Node card : metrics.getChildren()) {
            HBox.setHgrow(card, Priority.ALWAYS);
        }
        return metrics;
    }

    private VBox buildCpuPanel() {
        corePane.setPrefColumns(4);
        corePane.setMaxWidth(Double.MAX_VALUE);

        ScrollPane scrollPane = new ScrollPane(corePane);
        scrollPane.setFitToWidth(true);
        scrollPane.setMinHeight(155);
        scrollPane.setPrefHeight(190);

        return section("CPU Cores", scrollPane);
    }

    private VBox buildStoragePanel() {
        SplitPane storageSplit = new SplitPane(fileStoreTable, diskTable);
        storageSplit.setDividerPositions(0.58);
        storageSplit.setPrefHeight(245);
        return section("Storage", storageSplit);
    }

    private <T extends javafx.scene.Node> VBox section(String title, T content) {
        Label label = new Label(title);
        label.getStyleClass().add("section-title");
        VBox wrapper = new VBox(8, label, content);
        wrapper.getStyleClass().add("section");
        VBox.setVgrow(content, Priority.ALWAYS);
        return wrapper;
    }

    private void configureTables() {
        processTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        processTable.getColumns().setAll(List.of(
                intColumn("PID", DataGather.ProcessSnapshot::pid, 0.12),
                stringColumn("Name", DataGather.ProcessSnapshot::name, 0.30),
                stringColumn("User", DataGather.ProcessSnapshot::user, 0.18),
                stringColumn("CPU", process -> percent(process.cpuLoad()), 0.12),
                stringColumn("Memory", process -> formatBytes(process.memoryBytes()), 0.14),
                intColumn("Threads", DataGather.ProcessSnapshot::threads, 0.10),
                stringColumn("State", DataGather.ProcessSnapshot::state, 0.14)
        ));

        fileStoreTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        fileStoreTable.getColumns().setAll(List.of(
                stringColumn("Name", DataGather.FileStoreSnapshot::name, 0.22),
                stringColumn("Mount", DataGather.FileStoreSnapshot::mount, 0.20),
                stringColumn("Type", DataGather.FileStoreSnapshot::type, 0.12),
                stringColumn("Used", store -> formatBytes(store.usedBytes()), 0.16),
                stringColumn("Free", store -> formatBytes(store.usableBytes()), 0.16),
                stringColumn("Total", store -> formatBytes(store.totalBytes()), 0.16)
        ));

        diskTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        diskTable.getColumns().setAll(List.of(
                stringColumn("Disk", DataGather.DiskSnapshot::name, 0.18),
                stringColumn("Model", DataGather.DiskSnapshot::model, 0.34),
                stringColumn("Size", disk -> formatBytes(disk.size()), 0.14),
                stringColumn("Read/s", disk -> formatBytes(disk.readBytesPerSecond()), 0.14),
                stringColumn("Write/s", disk -> formatBytes(disk.writeBytesPerSecond()), 0.14),
                stringColumn("Queue", disk -> Long.toString(disk.queueLength()), 0.10)
        ));

        networkTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        networkTable.getColumns().setAll(List.of(
                stringColumn("Adapter", DataGather.NetworkSnapshot::displayName, 0.38),
                stringColumn("Recv/s", network -> formatBytes(network.receiveBytesPerSecond()), 0.16),
                stringColumn("Send/s", network -> formatBytes(network.sendBytesPerSecond()), 0.16),
                stringColumn("Received", network -> formatBytes(network.receivedBytes()), 0.16),
                stringColumn("Sent", network -> formatBytes(network.sentBytes()), 0.16),
                stringColumn("Speed", network -> network.speed() <= 0 ? "Unknown" : formatBits(network.speed()), 0.14)
        ));
    }

    private void refresh() {
        try {
            DataGather.SystemSnapshot snapshot = dataGather.snapshot();
            Platform.runLater(() -> applySnapshot(snapshot));
        } catch (RuntimeException exception) {
            Platform.runLater(() -> updatedLabel.setText("Refresh failed: " + exception.getMessage()));
        }
    }

    private void applySnapshot(DataGather.SystemSnapshot snapshot) {
        cpuCard.setValue(percent(snapshot.cpuLoad()), "Logical cores: " + snapshot.logicalCores(), snapshot.cpuLoad());
        memoryCard.setValue(
                formatBytes(snapshot.usedMemory()) + " / " + formatBytes(snapshot.totalMemory()),
                percent(divide(snapshot.usedMemory(), snapshot.totalMemory())),
                divide(snapshot.usedMemory(), snapshot.totalMemory())
        );
        swapCard.setValue(
                formatBytes(snapshot.usedSwap()) + " / " + formatBytes(snapshot.totalSwap()),
                percent(divide(snapshot.usedSwap(), snapshot.totalSwap())),
                divide(snapshot.usedSwap(), snapshot.totalSwap())
        );
        processCard.setValue(
                Integer.toString(snapshot.processCount()),
                "Threads: " + snapshot.threadCount(),
                0
        );

        osLabel.setText(snapshot.operatingSystem());
        processorLabel.setText(snapshot.processorName() + " | Physical cores: " + snapshot.physicalCores()
                + " | Logical cores: " + snapshot.logicalCores());
        uptimeLabel.setText("Uptime: " + formatDuration(snapshot.uptimeSeconds()));
        updatedLabel.setText("Updated " + TIME_FORMATTER.format(snapshot.capturedAt()));

        updateCorePane(snapshot.coreLoads());
        processTable.setItems(FXCollections.observableArrayList(snapshot.processes()));
        fileStoreTable.setItems(FXCollections.observableArrayList(snapshot.fileStores()));
        networkTable.setItems(FXCollections.observableArrayList(snapshot.networks()));
        diskTable.setItems(FXCollections.observableArrayList(snapshot.disks()));
    }

    private void updateCorePane(double[] coreLoads) {
        corePane.getChildren().clear();
        for (int i = 0; i < coreLoads.length; i++) {
            ProgressBar bar = new ProgressBar(coreLoads[i]);
            bar.setMaxWidth(Double.MAX_VALUE);
            Label label = new Label("CPU " + (i + 1));
            Label value = new Label(percent(coreLoads[i]));
            value.getStyleClass().add("muted");

            HBox row = new HBox(8, label, bar, value);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPrefWidth(245);
            HBox.setHgrow(bar, Priority.ALWAYS);
            corePane.getChildren().add(row);
        }
    }

    private static <T> TableColumn<T, String> stringColumn(String title, ValueProvider<T, String> provider, double widthRatio) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(provider.value(data.getValue())));
        column.setPrefWidth(900 * widthRatio);
        return column;
    }

    private static <T> TableColumn<T, Number> intColumn(String title, IntValueProvider<T> provider, double widthRatio) {
        TableColumn<T, Number> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(provider.value(data.getValue())));
        column.setPrefWidth(900 * widthRatio);
        return column;
    }

    private static String percent(double value) {
        return "%.1f%%".formatted(value * 100);
    }

    private static double divide(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, (double) numerator / denominator));
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB", "PB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return "%.1f %s".formatted(value, units[unit]);
    }

    private static String formatBits(long bits) {
        if (bits < 1000) {
            return bits + " bps";
        }
        String[] units = {"Kbps", "Mbps", "Gbps", "Tbps"};
        double value = bits;
        int unit = -1;
        while (value >= 1000 && unit < units.length - 1) {
            value /= 1000;
            unit++;
        }
        return "%.1f %s".formatted(value, units[unit]);
    }

    private static String formatDuration(long seconds) {
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        if (days > 0) {
            return "%dd %dh %dm".formatted(days, hours, minutes);
        }
        return "%dh %dm".formatted(hours, minutes);
    }

    public static void main(String[] args) {
        launch();
    }

    @FunctionalInterface
    private interface ValueProvider<T, R> {
        R value(T item);
    }

    @FunctionalInterface
    private interface IntValueProvider<T> {
        int value(T item);
    }

    private static final class MetricCard extends VBox {
        private final Label value = new Label();
        private final Label detail = new Label();
        private final ProgressBar progressBar = new ProgressBar();

        private MetricCard(String title, boolean showProgress) {
            Label titleLabel = new Label(title);
            titleLabel.getStyleClass().add("metric-title");
            value.getStyleClass().add("metric-value");
            detail.getStyleClass().add("muted");
            progressBar.setMaxWidth(Double.MAX_VALUE);
            progressBar.setVisible(showProgress);
            progressBar.setManaged(showProgress);

            getChildren().addAll(titleLabel, value, detail, progressBar);
            getStyleClass().add("metric-card");
            setMinWidth(0);
            setSpacing(7);
            setPadding(new Insets(12));
        }

        private void setValue(String valueText, String detailText, double progress) {
            value.setText(valueText);
            detail.setText(detailText);
            progressBar.setProgress(progress);
        }
    }
}
