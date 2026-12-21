
package com.example.ecommercewebapp.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Controller
public class CheckoutController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> cart(HttpSession session) {

        List<Map<String, Object>> cart =
                (List<Map<String, Object>>) session.getAttribute("cart");

        if (cart == null) {
            cart = new ArrayList<>();
            session.setAttribute("cart", cart);
        }

        return cart;
    }

    // Retrieve trusted product information from the database.
    private Map<String, Object> getProduct(String productId) {

        List<Map<String, Object>> products = jdbcTemplate.queryForList(
                "SELECT id, product_name, product_price, voucher_discount " +
                "FROM products WHERE id = ?::uuid",
                productId
        );

        if (products.isEmpty()) {
            throw new IllegalArgumentException("Product not found");
        }

        return products.get(0);
    }

    // Calculate the total using trusted database prices and discounts.
    private BigDecimal calculateTotal(List<Map<String, Object>> items) {

        BigDecimal total = BigDecimal.ZERO;

        for (Map<String, Object> item : items) {

            String productId = (String) item.get("productId");

            int quantity = (Integer) item.get("quantity");

            if (quantity <= 0 || quantity > 100) {
                throw new IllegalArgumentException("Invalid quantity");
            }

            Map<String, Object> product = getProduct(productId);

            BigDecimal price = new BigDecimal(
                    product.get("product_price").toString()
            );

            BigDecimal discount = new BigDecimal(
                    product.get("voucher_discount").toString()
            );

            if (price.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Invalid product price");
            }

            if (discount.compareTo(BigDecimal.ZERO) < 0 ||
                    discount.compareTo(new BigDecimal("100")) > 0) {
                throw new IllegalArgumentException("Invalid discount");
            }

            BigDecimal lineTotal = price.multiply(
                    BigDecimal.valueOf(quantity)
            );

            BigDecimal discountedTotal = lineTotal.subtract(
                    lineTotal.multiply(discount)
                            .divide(
                                    new BigDecimal("100"),
                                    2,
                                    RoundingMode.HALF_UP
                            )
            );

            total = total.add(discountedTotal);
        }

        return total.setScale(2, RoundingMode.HALF_UP);
    }

    // Add a product using its database ID.
    @PostMapping("/cart/add")
    public String addToCart(
            @RequestParam String productId,
            @RequestParam(defaultValue = "1") Integer quantity,
            HttpServletRequest request) {

        if (quantity == null || quantity <= 0 || quantity > 100) {
            throw new IllegalArgumentException("Invalid quantity");
        }

        Map<String, Object> product = getProduct(productId);

        Map<String, Object> item = new HashMap<>();

        item.put("productId", productId);
        item.put("productName", product.get("product_name"));
        item.put("quantity", quantity);

        cart(request.getSession(true)).add(item);

        return "redirect:/checkout";
    }

    // Display checkout page.
    @GetMapping("/checkout")
    public String checkoutPage(
            HttpServletRequest request,
            Model model) {

        HttpSession session = request.getSession(true);

        if (session.getAttribute("userId") == null) {
            return "redirect:/login?next=/checkout";
        }

        List<Map<String, Object>> items = cart(session);

        BigDecimal total = calculateTotal(items);

        // Display database-derived prices.
        List<Map<String, Object>> displayItems = new ArrayList<>();

        for (Map<String, Object> item : items) {

            Map<String, Object> product =
                    getProduct((String) item.get("productId"));

            Map<String, Object> displayItem = new HashMap<>();

            displayItem.put("productId", item.get("productId"));
            displayItem.put("productName", product.get("product_name"));
            displayItem.put("price", product.get("product_price"));
            displayItem.put("discount", product.get("voucher_discount"));
            displayItem.put("quantity", item.get("quantity"));

            displayItems.add(displayItem);
        }

        model.addAttribute("items", displayItems);
        model.addAttribute("total", total);

        return "checkout";
    }

    // Place order using server-calculated prices.
    @PostMapping("/checkout")
    public String placeOrder(
            @RequestParam String shippingName,
            @RequestParam(required = false) String shippingNotes,
            HttpServletRequest request,
            Model model) {

        HttpSession session = request.getSession(true);

        if (session.getAttribute("userId") == null) {
            return "redirect:/login?next=/checkout";
        }

        List<Map<String, Object>> items = cart(session);

        if (items.isEmpty()) {
            return "redirect:/checkout";
        }

        String effectiveUserId =
                (String) session.getAttribute("userId");

        if (effectiveUserId == null) {
            return "redirect:/login";
        }

        // Calculate total using trusted database values.
        BigDecimal total = calculateTotal(items);

        List<String> createdOrderIds = new ArrayList<>();

        for (Map<String, Object> item : items) {

            String productId = (String) item.get("productId");

            int quantity = (Integer) item.get("quantity");

            Map<String, Object> product = getProduct(productId);

            BigDecimal price = new BigDecimal(
                    product.get("product_price").toString()
            );

            BigDecimal discount = new BigDecimal(
                    product.get("voucher_discount").toString()
            );

            BigDecimal lineTotal = price.multiply(
                    BigDecimal.valueOf(quantity)
            );

            BigDecimal discounted = lineTotal.subtract(
                    lineTotal.multiply(discount)
                            .divide(
                                    new BigDecimal("100"),
                                    2,
                                    RoundingMode.HALF_UP
                            )
            );

            UUID orderId = UUID.randomUUID();

            jdbcTemplate.update(
                    "INSERT INTO orders (id, user_id, product_id, name, " +
                    "product_name, products_bought, voucher_discount, " +
                    "product_price, quantity, total_price, order_date, " +
                    "order_status, shipping_notes) " +
                    "VALUES (?, ?::uuid, ?::uuid, ?, ?, ?, ?, ?, ?, ?, " +
                    "now(), ?, ?)",

                    orderId,
                    effectiveUserId,
                    productId,
                    shippingName,
                    product.get("product_name"),
                    quantity,
                    discount,
                    price,
                    quantity,
                    discounted,
                    "Pending",
                    shippingNotes
            );

            createdOrderIds.add(orderId.toString());
        }

        session.removeAttribute("cart");

        model.addAttribute("orderIds", createdOrderIds);
        model.addAttribute("shippingNotes", shippingNotes);

        return "order-confirmation";
    }

    // Existing order retrieval endpoint.
    @GetMapping("/order/{id}")
    public String viewOrder(
            @PathVariable String id,
            Model model) {

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT o.id, o.product_name, o.quantity, o.total_price, " +
                "o.order_status, o.shipping_notes, o.order_date, " +
                "u.name, u.lastname, u.email_address " +
                "FROM orders o JOIN users u ON u.id = o.user_id " +
                "WHERE o.id = ?::uuid",
                id
        );

        if (rows.isEmpty()) {
            model.addAttribute("error", "Order not found");
            return "order-confirmation";
        }

        model.addAttribute("order", rows.get(0));

        return "order-confirmation";
    }
}




