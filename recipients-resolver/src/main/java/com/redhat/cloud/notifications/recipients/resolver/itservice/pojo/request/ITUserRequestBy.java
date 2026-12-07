package com.redhat.cloud.notifications.recipients.resolver.itservice.pojo.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;

public class ITUserRequestBy {

    @JsonInclude(NON_NULL)
    public AllOf allOf;

    @JsonInclude(NON_NULL)
    public List<String> userPrincipals;

    public WithPaging withPaging;
}
