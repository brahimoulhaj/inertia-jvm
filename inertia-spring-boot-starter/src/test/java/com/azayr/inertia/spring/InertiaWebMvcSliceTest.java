package com.azayr.inertia.spring;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static com.azayr.inertia.spring.test.InertiaMockMvc.inertia;
import static com.azayr.inertia.spring.test.InertiaMockMvc.page;
import static com.azayr.inertia.spring.test.InertiaMockMvc.partialReload;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@WebMvcTest(controllers = TestApplication.Pages.class, properties = "inertia.vite.enabled=false")
class InertiaWebMvcSliceTest {

    @Autowired
    MockMvc mvc;

    @Test
    void sliceIncludesInertia() throws Exception {
        mvc.perform(get("/page").with(inertia())).andExpect(page(p -> p.component("Page").deferred("default", "slow")));
        mvc.perform(get("/page").with(partialReload("Page", "slow")))
                .andExpect(page(p -> p.prop("slow", 1).missingProp("n").noErrors()));
    }
}
