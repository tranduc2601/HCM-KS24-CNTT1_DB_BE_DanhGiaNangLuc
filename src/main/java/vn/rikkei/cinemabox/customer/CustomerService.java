package vn.rikkei.cinemabox.customer;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.BadRequestException;
import vn.rikkei.cinemabox.common.ConflictException;
import vn.rikkei.cinemabox.common.PageResponse;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Transactional
    public CustomerResponse create(CreateCustomerRequest req) {
        String email = req.email().trim();
        if (customerRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email đã tồn tại: " + email);
        }
        Customer c = new Customer();
        c.setFullName(req.fullName().trim());
        c.setEmail(email);
        c.setPhone(req.phone());
        c.setMemberLevel(req.memberLevel() != null ? req.memberLevel() : "STANDARD");
        return CustomerResponse.from(customerRepository.save(c));
    }

    public CustomerResponse getById(Long id) {
        Customer c = customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + id));
        return CustomerResponse.from(c);
    }

    public PageResponse<CustomerResponse> list(int page, int size, String memberLevel) {
        if (page < 0) {
            throw new BadRequestException("page phải >= 0");
        }
        if (size < 1 || size > 25) {
            throw new BadRequestException("size phải từ 1 đến 25");
        }
        if (memberLevel != null && !"STANDARD".equals(memberLevel) && !"GOLD".equals(memberLevel)) {
            throw new BadRequestException("memberLevel chỉ nhận STANDARD hoặc GOLD");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").ascending());
        Page<Customer> result = (memberLevel == null)
                ? customerRepository.findAll(pageable)
                : customerRepository.findByMemberLevel(memberLevel, pageable);
        return PageResponse.from(result.map(CustomerResponse::from));
    }
}
