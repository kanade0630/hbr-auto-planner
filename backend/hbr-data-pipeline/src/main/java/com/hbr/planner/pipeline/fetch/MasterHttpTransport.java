package com.hbr.planner.pipeline.fetch;

import java.io.IOException;
import java.net.URI;

/** 便于离线单测替换的主数据 HTTP 传输接口。 */
@FunctionalInterface
public interface MasterHttpTransport {

    HttpResult get(URI uri) throws IOException, InterruptedException;
}
