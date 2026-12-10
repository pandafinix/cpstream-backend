package com.cpstream.backend.chat;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class AnonymousIdentityResponse {

    private String identity;

    private String name;
}
