package com.team5.onlineshopping.seller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team5.onlineshopping.common.enums.DeliveryStatus;
import com.team5.onlineshopping.common.enums.OrderItemStatus;
import com.team5.onlineshopping.common.enums.Role;
import com.team5.onlineshopping.security.CustomUserDetails;
import com.team5.onlineshopping.security.JwtService;
import com.team5.onlineshopping.seller.controller.SellerOrderController;
import com.team5.onlineshopping.seller.dto.CreateShipmentRequest;
import com.team5.onlineshopping.seller.dto.SellerItemDecisionRequest;
import com.team5.onlineshopping.seller.dto.SellerItemPackRequest;
import com.team5.onlineshopping.seller.dto.SellerOrderItemResponse;
import com.team5.onlineshopping.seller.dto.ShipmentHandoverRequest;
import com.team5.onlineshopping.seller.dto.ShipmentResponse;
import com.team5.onlineshopping.seller.service.SellerFulfilmentService;
import com.team5.onlineshopping.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
    value = SellerOrderController.class,
    excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@org.springframework.context.annotation.Import(com.team5.onlineshopping.config.SecurityConfig.class)
@DisplayName("SellerOrderController Slice Tests")
class SellerOrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private SellerFulfilmentService sellerFulfilmentService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private org.springframework.security.core.userdetails.UserDetailsService userDetailsService;

    private CustomUserDetails sellerUserDetails;
    private CustomUserDetails customerUserDetails;

    @BeforeEach
    void setUp() {
        User sellerUser = new User("seller@example.com", "hash", "Acme Store", "1234567890", Role.SELLER);
        sellerUser.setId(10L);
        sellerUserDetails = new CustomUserDetails(sellerUser);

        User customerUser = new User("cust@example.com", "hash", "Customer", "0987654321", Role.CUSTOMER);
        customerUser.setId(20L);
        customerUserDetails = new CustomUserDetails(customerUser);
    }

    @Test
    @DisplayName("GET /api/seller/order-items - unauthenticated returns 403 Forbidden")
    void getOrderItems_unauthenticated_returns403() throws Exception {
        mockMvc.perform(get("/api/seller/order-items"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/seller/order-items - customer role returns 403 Forbidden")
    void getOrderItems_customerRole_returns403() throws Exception {
        mockMvc.perform(get("/api/seller/order-items")
                        .with(user(customerUserDetails)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/seller/order-items - seller role returns 200 with items")
    void getOrderItems_sellerRole_returns200() throws Exception {
        SellerOrderItemResponse item = new SellerOrderItemResponse(
                500L, 100L, "ORD-001", 50L, "Laptop Stand", 2,
                new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("100.00"),
                OrderItemStatus.PENDING_SELLER_ACCEPTANCE, null, Instant.now()
        );

        when(sellerFulfilmentService.getSellerOrderItems(eq(10L), any()))
                .thenReturn(List.of(item));

        mockMvc.perform(get("/api/seller/order-items")
                        .with(user(sellerUserDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].orderItemId").value(500))
                .andExpect(jsonPath("$.data[0].productName").value("Laptop Stand"));
    }

    @Test
    @DisplayName("PATCH /api/seller/order-items/{id}/decision - valid ACCEPT returns 200")
    void decideOrderItem_accept_returns200() throws Exception {
        SellerItemDecisionRequest request = new SellerItemDecisionRequest("ACCEPT", null);
        SellerOrderItemResponse response = new SellerOrderItemResponse(
                500L, 100L, "ORD-001", 50L, "Laptop Stand", 2,
                new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("100.00"),
                OrderItemStatus.PROCESSING, null, Instant.now()
        );

        when(sellerFulfilmentService.decideOrderItem(eq(10L), eq(500L), any()))
                .thenReturn(response);

        mockMvc.perform(patch("/api/seller/order-items/500/decision")
                        .with(user(sellerUserDetails))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.itemStatus").value("PROCESSING"));
    }

    @Test
    @DisplayName("PATCH /api/seller/order-items/{id}/pack - valid request returns 200")
    void packOrderItem_returns200() throws Exception {
        SellerItemPackRequest request = new SellerItemPackRequest(new BigDecimal("1.25"), "Boxed");
        SellerOrderItemResponse response = new SellerOrderItemResponse(
                500L, 100L, "ORD-001", 50L, "Laptop Stand", 2,
                new BigDecimal("50.00"), BigDecimal.ZERO, new BigDecimal("100.00"),
                OrderItemStatus.PACKED, null, Instant.now()
        );

        when(sellerFulfilmentService.packOrderItem(eq(10L), eq(500L), any()))
                .thenReturn(response);

        mockMvc.perform(patch("/api/seller/order-items/500/pack")
                        .with(user(sellerUserDetails))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.itemStatus").value("PACKED"));
    }

    @Test
    @DisplayName("POST /api/seller/shipments - valid request returns 201 Created")
    void createShipment_returns201() throws Exception {
        CreateShipmentRequest request = new CreateShipmentRequest(100L, List.of(500L));
        ShipmentResponse response = new ShipmentResponse(
                999L, "SHP-20261108-ABCD", 100L, 10L, null,
                DeliveryStatus.UNASSIGNED, null, null, null, null, List.of(500L)
        );

        when(sellerFulfilmentService.createShipment(eq(10L), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/seller/shipments")
                        .with(user(sellerUserDetails))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.shipmentId").value(999))
                .andExpect(jsonPath("$.data.shipmentNumber").value("SHP-20261108-ABCD"));
    }

    @Test
    @DisplayName("POST /api/seller/shipments/{id}/handover - valid handover returns 200")
    void handoverShipment_returns200() throws Exception {
        ShipmentHandoverRequest request = new ShipmentHandoverRequest("HO-1234", "Handed over to van");
        ShipmentResponse response = new ShipmentResponse(
                999L, "SHP-20261108-ABCD", 100L, 10L, 8L,
                DeliveryStatus.PICKED_UP, null, "Handed over to van", Instant.now(), null, List.of(500L)
        );

        when(sellerFulfilmentService.handoverShipment(eq(10L), eq(999L), any()))
                .thenReturn(response);

        mockMvc.perform(post("/api/seller/shipments/999/handover")
                        .with(user(sellerUserDetails))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.deliveryStatus").value("PICKED_UP"));
    }
}
