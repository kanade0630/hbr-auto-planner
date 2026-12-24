package com.hbr.planner.server.web;

import org.springframework.web.bind.annotation.GetMapping;

@io.swagger.v3.oas.annotations.Hidden
@org.springframework.stereotype.Controller
public class SpaFallbackController {

    @GetMapping({
        "/{first:^(?!api$|v3$|swagger-ui$|error$|assets$)[^\\.]+}",
        "/{first:^(?!api$|v3$|swagger-ui$|error$|assets$)[^\\.]+}/{second:[^\\.]+}",
        "/{first:^(?!api$|v3$|swagger-ui$|error$|assets$)[^\\.]+}/{second:[^\\.]+}/{third:[^\\.]+}",
        "/{first:^(?!api$|v3$|swagger-ui$|error$|assets$)[^\\.]+}/{second:[^\\.]+}/{third:[^\\.]+}/{fourth:[^\\.]+}"
    })
    public String forwardToSpa() {
        return "forward:/index.html";
    }
}
