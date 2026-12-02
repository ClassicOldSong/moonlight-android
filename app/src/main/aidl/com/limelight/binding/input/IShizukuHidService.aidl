package com.limelight.binding.input;

interface IShizukuHidService {
    void destroy() = 16777114;
    boolean sendReport(String macAddress, byte reportType, String hexReport) = 1;
    boolean sendData(String macAddress, String hexData) = 2;
}
