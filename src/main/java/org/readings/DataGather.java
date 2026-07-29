package org.readings;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HWDiskStore;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;
import oshi.hardware.VirtualMemory;
import oshi.software.os.OSFileStore;
import oshi.software.os.OSProcess;
import oshi.software.os.OperatingSystem;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DataGather {
    private static final int TOP_PROCESS_LIMIT = 15;

    private final SystemInfo systemInfo = new SystemInfo();
    private final HardwareAbstractionLayer hardware = systemInfo.getHardware();
    private final OperatingSystem operatingSystem = systemInfo.getOperatingSystem();
    private final CentralProcessor processor = hardware.getProcessor();
    private final GlobalMemory memory = hardware.getMemory();

    private long[] previousCpuTicks = processor.getSystemCpuLoadTicks();
    private long[][] previousProcessorTicks = processor.getProcessorCpuLoadTicks();
    private final Map<Integer, OSProcess> previousProcesses = new HashMap<>();
    private final Map<String, IoCounter> previousDiskCounters = new HashMap<>();
    private final Map<String, IoCounter> previousNetworkCounters = new HashMap<>();

    public synchronized SystemSnapshot snapshot() {
        double cpuLoad = processor.getSystemCpuLoadBetweenTicks(previousCpuTicks);
        previousCpuTicks = processor.getSystemCpuLoadTicks();

        double[] coreLoads = processor.getProcessorCpuLoadBetweenTicks(previousProcessorTicks);
        previousProcessorTicks = processor.getProcessorCpuLoadTicks();

        long totalMemory = memory.getTotal();
        long availableMemory = memory.getAvailable();
        VirtualMemory virtualMemory = memory.getVirtualMemory();

        return new SystemSnapshot(
                Instant.now(),
                operatingSystem.toString(),
                processor.getProcessorIdentifier().getName(),
                processor.getPhysicalProcessorCount(),
                processor.getLogicalProcessorCount(),
                clamp(cpuLoad),
                clampAll(coreLoads),
                totalMemory,
                totalMemory - availableMemory,
                virtualMemory.getSwapTotal(),
                virtualMemory.getSwapUsed(),
                operatingSystem.getProcessCount(),
                operatingSystem.getThreadCount(),
                operatingSystem.getSystemUptime(),
                disks(),
                fileStores(),
                networks(),
                topProcesses()
        );
    }

    private List<DiskSnapshot> disks() {
        List<DiskSnapshot> disks = new ArrayList<>();
        for (HWDiskStore disk : hardware.getDiskStores()) {
            disk.updateAttributes();
            IoRate rate = rateFor(previousDiskCounters, disk.getName(), disk.getReadBytes(), disk.getWriteBytes(), disk.getTimeStamp());
            disks.add(new DiskSnapshot(
                    disk.getName(),
                    disk.getModel(),
                    disk.getSize(),
                    disk.getReadBytes(),
                    disk.getWriteBytes(),
                    rate.readBytesPerSecond(),
                    rate.writeBytesPerSecond(),
                    disk.getCurrentQueueLength()
            ));
        }
        return disks;
    }

    private List<FileStoreSnapshot> fileStores() {
        return operatingSystem.getFileSystem().getFileStores().stream()
                .filter(store -> store.getTotalSpace() > 0)
                .map(this::fileStore)
                .sorted(Comparator.comparing(FileStoreSnapshot::mount))
                .toList();
    }

    private FileStoreSnapshot fileStore(OSFileStore store) {
        long total = store.getTotalSpace();
        long usable = store.getUsableSpace();
        return new FileStoreSnapshot(
                displayOrFallback(store.getLabel(), store.getName()),
                store.getMount(),
                store.getType(),
                total,
                total - usable,
                usable
        );
    }

    private List<NetworkSnapshot> networks() {
        List<NetworkSnapshot> networks = new ArrayList<>();
        for (NetworkIF network : hardware.getNetworkIFs(true)) {
            network.updateAttributes();
            IoRate rate = rateFor(
                    previousNetworkCounters,
                    network.getName(),
                    network.getBytesRecv(),
                    network.getBytesSent(),
                    network.getTimeStamp()
            );
            networks.add(new NetworkSnapshot(
                    network.getName(),
                    displayOrFallback(network.getDisplayName(), network.getName()),
                    network.getBytesRecv(),
                    network.getBytesSent(),
                    rate.readBytesPerSecond(),
                    rate.writeBytesPerSecond(),
                    network.getSpeed()
            ));
        }
        networks.sort(Comparator.comparingLong((NetworkSnapshot network) ->
                network.receiveBytesPerSecond() + network.sendBytesPerSecond()).reversed());
        return networks;
    }

    private List<ProcessSnapshot> topProcesses() {
        Map<Integer, OSProcess> currentProcesses = new HashMap<>();
        List<ProcessSnapshot> processes = new ArrayList<>();

        for (OSProcess process : operatingSystem.getProcesses()) {
            OSProcess previous = previousProcesses.get(process.getProcessID());
            double cpuLoad = previous == null
                    ? process.getProcessCpuLoadCumulative()
                    : process.getProcessCpuLoadBetweenTicks(previous);

            currentProcesses.put(process.getProcessID(), process);
            processes.add(new ProcessSnapshot(
                    process.getProcessID(),
                    process.getName(),
                    process.getUser(),
                    clamp(cpuLoad),
                    process.getResidentSetSize(),
                    process.getThreadCount(),
                    process.getState().name()
            ));
        }

        previousProcesses.clear();
        previousProcesses.putAll(currentProcesses);

        return processes.stream()
                .sorted(Comparator.comparingDouble(ProcessSnapshot::cpuLoad).reversed())
                .limit(TOP_PROCESS_LIMIT)
                .toList();
    }

    private IoRate rateFor(Map<String, IoCounter> previousCounters, String key, long readBytes, long writeBytes, long timestamp) {
        IoCounter previous = previousCounters.put(key, new IoCounter(readBytes, writeBytes, timestamp));
        if (previous == null || timestamp <= previous.timestamp()) {
            return new IoRate(0, 0);
        }

        double seconds = (timestamp - previous.timestamp()) / 1000.0;
        return new IoRate(
                Math.max(0, Math.round((readBytes - previous.readBytes()) / seconds)),
                Math.max(0, Math.round((writeBytes - previous.writeBytes()) / seconds))
        );
    }

    private static String displayOrFallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0;
        }
        return Math.max(0, Math.min(1, value));
    }

    private static double[] clampAll(double[] values) {
        double[] clamped = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            clamped[i] = clamp(values[i]);
        }
        return clamped;
    }

    public record SystemSnapshot(
            Instant capturedAt,
            String operatingSystem,
            String processorName,
            int physicalCores,
            int logicalCores,
            double cpuLoad,
            double[] coreLoads,
            long totalMemory,
            long usedMemory,
            long totalSwap,
            long usedSwap,
            int processCount,
            int threadCount,
            long uptimeSeconds,
            List<DiskSnapshot> disks,
            List<FileStoreSnapshot> fileStores,
            List<NetworkSnapshot> networks,
            List<ProcessSnapshot> processes
    ) {
    }

    public record DiskSnapshot(
            String name,
            String model,
            long size,
            long readBytes,
            long writeBytes,
            long readBytesPerSecond,
            long writeBytesPerSecond,
            long queueLength
    ) {
    }

    public record FileStoreSnapshot(
            String name,
            String mount,
            String type,
            long totalBytes,
            long usedBytes,
            long usableBytes
    ) {
    }

    public record NetworkSnapshot(
            String name,
            String displayName,
            long receivedBytes,
            long sentBytes,
            long receiveBytesPerSecond,
            long sendBytesPerSecond,
            long speed
    ) {
    }

    public record ProcessSnapshot(
            int pid,
            String name,
            String user,
            double cpuLoad,
            long memoryBytes,
            int threads,
            String state
    ) {
    }

    private record IoCounter(long readBytes, long writeBytes, long timestamp) {
    }

    private record IoRate(long readBytesPerSecond, long writeBytesPerSecond) {
    }
}
