package com.hbr.planner.model.ir;

/**
 * 母版数据版本信息。
 */
public record MasterVersionInfo(String version, String date, String sha256, String assetLayout) {

    public MasterVersionInfo {
        version = IrCollections.emptyIfNull(version);
        date = IrCollections.emptyIfNull(date);
        sha256 = IrCollections.emptyIfNull(sha256);
        assetLayout = IrCollections.emptyIfNull(assetLayout);
    }
}
