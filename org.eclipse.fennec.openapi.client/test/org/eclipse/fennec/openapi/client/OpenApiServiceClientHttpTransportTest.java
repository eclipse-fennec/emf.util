/**
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.fennec.openapi.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.fennec.openapi.ecore.OpenApiImporter;
import org.eclipse.fennec.openapi.ecore.OpenApiModel;
import org.eclipse.fennec.service.api.HttpStatusException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * The transport is the caller's choice (#120). The JDK default {@link HttpClient} speaks HTTP/2
 * and, over plain {@code http://}, offers {@code Upgrade: h2c} with its first request — which
 * some servers answer with {@code 400 Invalid Upgrade header}. The local server here behaves
 * exactly like that.
 */
@DisplayName("OpenApiServiceClient: a supplied HttpClient is the transport")
class OpenApiServiceClientHttpTransportTest {

	private static final String DOC = """
			{"openapi":"3.0.0","info":{"title":"t","version":"1"},
			 "paths":{"/pet":{"get":{"operationId":"getPet","responses":{"200":{"description":"ok",
			   "content":{"application/json":{"schema":{"$ref":"#/components/schemas/Pet"}}}}}}}},
			 "components":{"schemas":{"Pet":{"type":"object","properties":{"name":{"type":"string"}}}}}}
			""";

	private HttpServer server;
	private OpenApiModel model;

	@BeforeEach
	void setUp() throws IOException {
		model = OpenApiImporter.fromJson(DOC.getBytes(StandardCharsets.UTF_8));
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			boolean upgrade = exchange.getRequestHeaders().containsKey("Upgrade");
			byte[] body = (upgrade ? "Invalid Upgrade header" : "{\"name\":\"Rex\"}")
					.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", upgrade ? "text/plain" : "application/json");
			exchange.sendResponseHeaders(upgrade ? 400 : 200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
	}

	private URI baseUri() {
		return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
	}

	@Test
	@DisplayName("the default client offers the h2c upgrade, which such a server rejects")
	void defaultClientOffersTheUpgrade() {
		try (OpenApiServiceClient client = new OpenApiServiceClient(baseUri(), model)) {
			assertThatThrownBy(() -> client.invoke(model.operation("getPet"), null))
					.isInstanceOf(HttpStatusException.class)
					.hasMessageContaining("400")
					.hasMessageContaining("Invalid Upgrade header");
		}
	}

	@Test
	@DisplayName("a supplied HTTP/1.1 client reaches the server")
	void suppliedHttp11ClientIsUsed() {
		try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
				OpenApiServiceClient client = new OpenApiServiceClient(baseUri(), model, http)) {

			EObject pet = client.invoke(model.operation("getPet"), null);

			assertThat(pet.eGet(pet.eClass().getEStructuralFeature("name"))).isEqualTo("Rex");
			assertThat(client.unwrap(HttpClient.class)).containsSame(http);
		}
	}

	@Test
	@DisplayName("close() leaves a supplied client open and closes its own")
	void closeOnlyClosesTheOwnClient() {
		try (HttpClient supplied = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
			new OpenApiServiceClient(baseUri(), model, supplied).close();
			assertThat(supplied.isTerminated()).isFalse();
		}

		OpenApiServiceClient client = new OpenApiServiceClient(baseUri(), model);
		HttpClient own = client.unwrap(HttpClient.class).orElseThrow();
		client.close();
		assertThat(own.isTerminated()).isTrue();
	}
}
