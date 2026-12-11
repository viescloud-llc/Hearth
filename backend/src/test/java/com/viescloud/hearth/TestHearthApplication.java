package com.viescloud.hearth;

import org.springframework.boot.SpringApplication;

public class TestHearthApplication {

	public static void main(String[] args) {
		SpringApplication.from(HearthApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
