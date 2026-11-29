-- Expected values from the reference circuit's own nets, not from P8B.
library ieee; use ieee.std_logic_1164.all;
entity tb_ref_c22 is end entity;
architecture sim of tb_ref_c22 is
  signal in_a : std_logic := '0';
  signal in_b : std_logic := '0';
  signal in_c : std_logic := '0';
  signal in_d : std_logic := '0';
  signal out_z : std_logic;
begin
  dut : entity work.ref_c22 port map (in_a => in_a, in_b => in_b, in_c => in_c, in_d => in_d, out_z => out_z);
  process begin
    in_a <= '0'; in_b <= '0'; in_c <= '0'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0000 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '0'; in_c <= '0'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0001 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '0'; in_c <= '1'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0010 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '0'; in_c <= '1'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0011 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; in_c <= '0'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0100 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; in_c <= '0'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0101 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; in_c <= '1'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0110 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; in_c <= '1'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 0111 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; in_c <= '0'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1000 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; in_c <= '0'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1001 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; in_c <= '1'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1010 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; in_c <= '1'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1011 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; in_c <= '0'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1100 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; in_c <= '0'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1101 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; in_c <= '1'; in_d <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1110 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; in_c <= '1'; in_d <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c22: inputs 1111 output out_z expected 0" severity failure;
    report "PASS ref_c22: 16 combinations" severity note;
    wait;
  end process;
end architecture;
